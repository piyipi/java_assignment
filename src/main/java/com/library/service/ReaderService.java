package com.library.service;

import com.library.exception.BusinessException;
import com.library.model.BorrowRecord;
import com.library.model.Reader;
import com.library.model.ReaderSearchCriteria;
import com.library.repository.BorrowRecordRepository;
import com.library.repository.FileCommitCoordinator;
import com.library.repository.ReaderRepository;

import java.time.Clock;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;

/**
 * 读者管理业务服务。
 *
 * <p>负责读者注册、资料修改、逻辑删除、关键词查询与删除限制。
 * 注册日期通过注入的 {@link Clock} 获取，保证测试可重复。</p>
 */
public final class ReaderService {

    private final ReaderRepository readerRepository;
    private final BorrowRecordRepository recordRepository;
    private final FileCommitCoordinator commitCoordinator;
    private final Clock clock;

    /**
     * 创建读者服务。
     *
     * @param readerRepository  读者仓储
     * @param recordRepository  借阅记录仓储（用于统计未归还数量）
     * @param commitCoordinator 文件保存协调器
     * @param clock             业务时钟
     */
    public ReaderService(ReaderRepository readerRepository,
                         BorrowRecordRepository recordRepository,
                         FileCommitCoordinator commitCoordinator,
                         Clock clock) {
        this.readerRepository = Objects.requireNonNull(readerRepository, "读者仓储不能为空");
        this.recordRepository = Objects.requireNonNull(recordRepository, "借阅记录仓储不能为空");
        this.commitCoordinator = Objects.requireNonNull(commitCoordinator, "保存协调器不能为空");
        this.clock = Objects.requireNonNull(clock, "时钟不能为空");
    }

    /**
     * 注册新读者，注册日期取当前业务时钟日期，初始状态为正常。
     *
     * @param name  姓名
     * @param phone 电话
     * @param email 可选邮箱
     * @return 注册后的读者副本
     * @throws com.library.exception.ValidationException 字段不合法时抛出
     */
    public Reader registerReader(String name, String phone, String email) {
        List<Reader> readersBefore = readerRepository.snapshot();
        try {
            String readerId = readerRepository.nextId();
            Reader reader = new Reader(readerId, name, phone, email, LocalDate.now(clock));
            readerRepository.put(reader);
            commitCoordinator.commit(List.of(readerRepository.prepareWrite()));
            return reader.copy();
        } catch (RuntimeException e) {
            readerRepository.restore(readersBefore);
            throw e;
        }
    }

    /**
     * 修改正常状态读者的姓名、电话与邮箱。
     *
     * @param readerId 读者编号
     * @param name     新姓名
     * @param phone    新电话
     * @param email    新邮箱，空值会清空邮箱
     * @return 修改后的读者副本
     * @throws com.library.exception.ValidationException 字段不合法时抛出
     * @throws BusinessException 读者不存在或已删除时抛出
     */
    public Reader updateReader(String readerId, String name, String phone, String email) {
        List<Reader> readersBefore = readerRepository.snapshot();
        try {
            Reader existing = requireActiveReader(readerId);
            Reader updated = existing.copy();
            updated.updateContact(name, phone, email);
            readerRepository.put(updated);
            commitCoordinator.commit(List.of(readerRepository.prepareWrite()));
            return updated.copy();
        } catch (RuntimeException e) {
            readerRepository.restore(readersBefore);
            throw e;
        }
    }

    /**
     * 逻辑删除读者；存在未归还借阅时拒绝删除。
     *
     * @param readerId 读者编号
     * @throws BusinessException 读者不存在、已删除或仍有未归还借阅时抛出
     */
    public void deleteReader(String readerId) {
        List<Reader> readersBefore = readerRepository.snapshot();
        try {
            Reader existing = requireActiveReader(readerId);
            int activeLoans = activeLoanCount(existing.getReaderId());
            if (activeLoans > 0) {
                throw new BusinessException("删除失败：读者 " + existing.getReaderId() + "（"
                        + existing.getName() + "）仍有 " + activeLoans + " 本未归还，不能删除");
            }
            Reader deleted = existing.copy();
            deleted.markDeleted(0);
            readerRepository.put(deleted);
            commitCoordinator.commit(List.of(readerRepository.prepareWrite()));
        } catch (RuntimeException e) {
            readerRepository.restore(readersBefore);
            throw e;
        }
    }

    /**
     * 按编号获取正常状态读者。
     *
     * @param readerId 读者编号
     * @return 读者副本
     * @throws BusinessException 编号为空、读者不存在或已删除时抛出
     */
    public Reader getActiveReader(String readerId) {
        return requireActiveReader(readerId);
    }

    /**
     * 查找读者（包含已逻辑删除），仅用于历史借阅记录展示与追溯。
     *
     * @param readerId 读者编号
     * @return 读者副本，编号为空或不存在时返回空
     */
    public Optional<Reader> findReaderIncludingDeleted(String readerId) {
        String normalized = normalizeId(readerId);
        if (normalized.isEmpty()) {
            return Optional.empty();
        }
        return readerRepository.findById(normalized);
    }

    /**
     * 查询全部正常状态读者，按读者编号升序排列。
     *
     * @return 读者副本列表
     */
    public List<Reader> listActiveReaders() {
        return searchReaders(ReaderSearchCriteria.empty());
    }

    /**
     * 按关键词查询正常状态读者：对编号、姓名、电话做忽略大小写的子串匹配。
     *
     * @param criteria 查询条件，不能为 {@code null}
     * @return 匹配的读者副本列表
     */
    public List<Reader> searchReaders(ReaderSearchCriteria criteria) {
        Objects.requireNonNull(criteria, "查询条件不能为空");
        String keyword = criteria.keyword().toLowerCase(Locale.ROOT);
        List<Reader> result = new ArrayList<>();
        for (Reader reader : readerRepository.findAll()) {
            if (!reader.isActive()) {
                continue;
            }
            if (keyword.isEmpty()
                    || reader.getReaderId().toLowerCase(Locale.ROOT).contains(keyword)
                    || reader.getName().toLowerCase(Locale.ROOT).contains(keyword)
                    || reader.getPhone().toLowerCase(Locale.ROOT).contains(keyword)) {
                result.add(reader);
            }
        }
        return List.copyOf(result);
    }

    private Reader requireActiveReader(String readerId) {
        String normalized = normalizeId(readerId);
        if (normalized.isEmpty()) {
            throw new BusinessException("读者编号不能为空");
        }
        Reader reader = readerRepository.findById(normalized)
                .orElseThrow(() -> new BusinessException("读者不存在：" + normalized));
        if (!reader.isActive()) {
            throw new BusinessException("读者已删除，无法操作：" + normalized);
        }
        return reader;
    }

    private int activeLoanCount(String readerId) {
        int count = 0;
        for (BorrowRecord record : recordRepository.findAll()) {
            if (!record.isReturned() && record.getReaderId().equals(readerId)) {
                count++;
            }
        }
        return count;
    }

    private static String normalizeId(String id) {
        return id == null ? "" : id.trim();
    }
}
