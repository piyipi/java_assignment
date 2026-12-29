package com.library.repository;

import com.library.exception.DataAccessException;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * CSV 文件保存单元：临时文件 + 备份 + 替换 + 失败回滚。
 *
 * <p>提交分三个阶段：</p>
 * <ol>
 *     <li>把所有内容写入同目录的 {@code .tmp} 文件并关闭；</li>
 *     <li>把已存在的目标文件复制为 {@code .bak} 备份；</li>
 *     <li>逐个用临时文件替换目标文件，任一步失败时用备份恢复已替换文件、删除新增文件。</li>
 * </ol>
 *
 * <p>单文件优先使用 {@code ATOMIC_MOVE}，不支持时回退到普通替换。整个提交过程是单进程内语义，
 * 不提供跨进程并发控制。</p>
 */
public final class CsvFileTransaction implements FileCommitCoordinator {

    private final FileReplacer replacer;

    /**
     * 文件替换动作抽象，默认实现使用原子移动，测试可注入故障。
     */
    @FunctionalInterface
    interface FileReplacer {
        void replace(Path source, Path target) throws IOException;
    }

    /**
     * 使用默认文件替换实现创建保存协调器。
     */
    public CsvFileTransaction() {
        this(CsvFileTransaction::moveReplacing);
    }

    CsvFileTransaction(FileReplacer replacer) {
        this.replacer = Objects.requireNonNull(replacer, "文件替换器不能为空");
    }

    @Override
    public void commit(List<CsvFilePayload> payloads) {
        if (payloads == null) {
            throw new DataAccessException("保存失败：文件清单不能为空");
        }
        if (payloads.isEmpty()) {
            return;
        }
        List<StagedFile> stagedFiles = new ArrayList<>();
        Set<Path> targets = new HashSet<>();
        try {
            for (CsvFilePayload payload : payloads) {
                Path target = payload.path().toAbsolutePath().normalize();
                if (!targets.add(target)) {
                    throw new IOException("同一保存单元中出现重复目标文件：" + target);
                }
                if (Files.isDirectory(target)) {
                    throw new IOException("目标路径是目录而不是文件：" + target);
                }
                Path parent = target.getParent();
                if (parent == null) {
                    throw new IOException("目标文件缺少父目录：" + target);
                }
                Files.createDirectories(parent);
                Path temp = siblingWithSuffix(target, ".tmp");
                StagedFile stagedFile = new StagedFile(target, temp, siblingWithSuffix(target, ".bak"));
                stagedFiles.add(stagedFile);
                Files.writeString(temp, payload.content(), StandardCharsets.UTF_8,
                        StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING, StandardOpenOption.WRITE);
            }
        } catch (IOException e) {
            cleanupTemps(stagedFiles);
            throw new DataAccessException("保存数据失败，数据未修改：" + e.getMessage(), e);
        }

        try {
            for (StagedFile file : stagedFiles) {
                if (Files.exists(file.target)) {
                    Files.copy(file.target, file.backup, StandardCopyOption.REPLACE_EXISTING);
                    file.hadOriginal = true;
                }
            }
        } catch (IOException e) {
            cleanupTemps(stagedFiles);
            cleanupBackups(stagedFiles);
            throw new DataAccessException("保存数据失败，数据未修改：" + e.getMessage(), e);
        }

        List<StagedFile> replaced = new ArrayList<>();
        try {
            for (StagedFile file : stagedFiles) {
                replacer.replace(file.temp, file.target);
                replaced.add(file);
            }
        } catch (IOException | RuntimeException e) {
            IOException rollbackError = rollback(replaced);
            cleanupTemps(stagedFiles);
            if (rollbackError == null) {
                cleanupBackups(stagedFiles);
                throw new DataAccessException("保存数据失败，已回滚到操作前状态：" + e.getMessage(), e);
            }
            DataAccessException failure = new DataAccessException(
                    "保存数据失败，且回滚未完全成功，请检查同目录 .bak 备份文件：" + e.getMessage(), e);
            failure.addSuppressed(rollbackError);
            throw failure;
        }

        cleanupBackups(stagedFiles);
    }

    private static void moveReplacing(Path source, Path target) throws IOException {
        try {
            Files.move(source, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } catch (AtomicMoveNotSupportedException e) {
            Files.move(source, target, StandardCopyOption.REPLACE_EXISTING);
        }
    }

    private IOException rollback(List<StagedFile> replaced) {
        IOException firstError = null;
        for (int i = replaced.size() - 1; i >= 0; i--) {
            StagedFile file = replaced.get(i);
            try {
                if (file.hadOriginal) {
                    Files.copy(file.backup, file.target, StandardCopyOption.REPLACE_EXISTING);
                } else {
                    Files.deleteIfExists(file.target);
                }
            } catch (IOException e) {
                if (firstError == null) {
                    firstError = e;
                } else {
                    firstError.addSuppressed(e);
                }
            }
        }
        return firstError;
    }

    private static Path siblingWithSuffix(Path target, String suffix) {
        return target.resolveSibling(target.getFileName().toString() + suffix);
    }

    private static void cleanupTemps(List<StagedFile> stagedFiles) {
        for (StagedFile file : stagedFiles) {
            deleteQuietly(file.temp);
        }
    }

    private static void cleanupBackups(List<StagedFile> stagedFiles) {
        for (StagedFile file : stagedFiles) {
            deleteQuietly(file.backup);
        }
    }

    private static void deleteQuietly(Path path) {
        try {
            Files.deleteIfExists(path);
        } catch (IOException e) {
            path.toFile().deleteOnExit();
        }
    }

    private static final class StagedFile {
        private final Path target;
        private final Path temp;
        private final Path backup;
        private boolean hadOriginal;

        private StagedFile(Path target, Path temp, Path backup) {
            this.target = target;
            this.temp = temp;
            this.backup = backup;
        }
    }
}
