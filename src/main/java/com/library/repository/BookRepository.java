package com.library.repository;

import com.library.model.Book;

import java.util.List;
import java.util.Optional;

/**
 * 图书仓储接口：管理内存中的图书集合与图书 CSV 文件的序列化内容。
 *
 * <p>该接口不负责业务规则（例如 ISBN 全库唯一、删除限制），由服务层决定是否调用写操作。
 * 所有查询返回副本，调用方无法通过返回值直接修改仓储内部状态。</p>
 */
public interface BookRepository {

    /**
     * 返回全部图书（含已删除），按图书编号升序排列。
     *
     * @return 图书副本列表
     */
    List<Book> findAll();

    /**
     * 按编号查找图书（含已删除）。
     *
     * @param bookId 图书编号
     * @return 图书副本，不存在时为空
     */
    Optional<Book> findById(String bookId);

    /**
     * 基于全部已存在编号（含已删除）生成下一个图书编号。
     *
     * @return 新编号
     */
    String nextId();

    /**
     * 写入或替换一本图书的副本到内存集合，不直接写磁盘。
     *
     * @param book 图书对象
     */
    void put(Book book);

    /**
     * 返回当前全部图书的深拷贝快照，用于保存失败后的内存回滚。
     *
     * @return 快照列表
     */
    List<Book> snapshot();

    /**
     * 用快照替换内存集合。
     *
     * @param snapshot 之前保存的快照
     */
    void restore(List<Book> snapshot);

    /**
     * 生成当前内存数据的待提交文件内容。
     *
     * @return 包括绝对路径与完整 CSV 文本的载荷
     */
    CsvFilePayload prepareWrite();
}
