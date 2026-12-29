package com.library.repository;

import com.library.model.Reader;

import java.util.List;
import java.util.Optional;

/**
 * 读者仓储接口：管理内存中的读者集合与读者 CSV 文件的序列化内容。
 *
 * <p>所有查询返回副本；内存变更不会自动落盘，需由服务层通过
 * {@link FileCommitCoordinator} 提交 {@link #prepareWrite()} 的结果。</p>
 */
public interface ReaderRepository {

    /**
     * 返回全部读者（含已删除），按读者编号升序排列。
     *
     * @return 读者副本列表
     */
    List<Reader> findAll();

    /**
     * 按编号查找读者（含已删除）。
     *
     * @param readerId 读者编号
     * @return 读者副本，不存在时为空
     */
    Optional<Reader> findById(String readerId);

    /**
     * 基于全部已存在编号（含已删除）生成下一个读者编号。
     *
     * @return 新编号
     */
    String nextId();

    /**
     * 写入或替换一位读者的副本到内存集合，不直接写磁盘。
     *
     * @param reader 读者对象
     */
    void put(Reader reader);

    /**
     * 返回当前全部读者的深拷贝快照，用于保存失败后的内存回滚。
     *
     * @return 快照列表
     */
    List<Reader> snapshot();

    /**
     * 用快照替换内存集合。
     *
     * @param snapshot 之前保存的快照
     */
    void restore(List<Reader> snapshot);

    /**
     * 生成当前内存数据的待提交文件内容。
     *
     * @return 包括绝对路径与完整 CSV 文本的载荷
     */
    CsvFilePayload prepareWrite();
}
