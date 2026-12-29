package com.library.repository;

import java.util.List;

/**
 * 多文件保存协调器抽象。
 *
 * <p>服务层通过该接口把一次业务操作涉及的所有文件作为一个保存单元提交，
 * 不感知 CSV 格式、临时文件与备份细节。</p>
 */
public interface FileCommitCoordinator {

    /**
     * 将给定文件内容作为同一个保存单元提交。
     *
     * <p>实现必须保证：要么全部文件成功替换；要么抛出
     * {@link com.library.exception.DataAccessException} 且所有目标文件保持操作前状态。</p>
     *
     * @param payloads 待保存的文件内容列表
     */
    void commit(List<CsvFilePayload> payloads);
}
