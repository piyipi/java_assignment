package com.library.repository;

import com.library.model.BorrowRecord;

import java.util.List;
import java.util.Optional;

/**
 * 借阅记录仓储接口：管理内存中的借阅记录集合与借阅记录 CSV 文件的序列化内容。
 *
 * <p>借阅记录只能新增和更新（归还），不做物理或逻辑删除。所有查询返回副本。</p>
 */
public interface BorrowRecordRepository {

    /**
     * 返回全部借阅记录，按记录编号升序排列。
     *
     * @return 借阅记录副本列表
     */
    List<BorrowRecord> findAll();

    /**
     * 按编号查找借阅记录。
     *
     * @param recordId 借阅记录编号
     * @return 借阅记录副本，不存在时为空
     */
    Optional<BorrowRecord> findById(String recordId);

    /**
     * 基于全部已存在编号生成下一个借阅记录编号。
     *
     * @return 新编号
     */
    String nextId();

    /**
     * 写入或替换一条借阅记录的副本到内存集合，不直接写磁盘。
     *
     * @param record 借阅记录
     */
    void put(BorrowRecord record);

    /**
     * 返回当前全部借阅记录的深拷贝快照，用于保存失败后的内存回滚。
     *
     * @return 快照列表
     */
    List<BorrowRecord> snapshot();

    /**
     * 用快照替换内存集合。
     *
     * @param snapshot 之前保存的快照
     */
    void restore(List<BorrowRecord> snapshot);

    /**
     * 生成当前内存数据的待提交文件内容。
     *
     * @return 包括绝对路径与完整 CSV 文本的载荷
     */
    CsvFilePayload prepareWrite();
}
