package com.library.repository;

import java.nio.file.Path;

/**
 * 待提交的单个 CSV 文件内容。
 *
 * @param path    目标文件路径
 * @param content 完整文件内容（UTF-8 文本，包含表头）
 */
public record CsvFilePayload(Path path, String content) {

    /**
     * 校验载荷参数。
     */
    public CsvFilePayload {
        if (path == null) {
            throw new IllegalArgumentException("目标文件路径不能为空");
        }
        if (content == null) {
            throw new IllegalArgumentException("文件内容不能为空");
        }
    }
}
