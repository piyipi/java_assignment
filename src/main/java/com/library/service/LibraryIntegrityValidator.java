package com.library.service;

import com.library.exception.DataAccessException;
import com.library.model.Book;
import com.library.model.BorrowRecord;
import com.library.model.Reader;
import com.library.repository.BookRepository;
import com.library.repository.BorrowRecordRepository;
import com.library.repository.ReaderRepository;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 启动阶段跨文件数据一致性校验器。
 *
 * <p>各 CSV 仓储只负责单行字段校验；本类在三个文件全部加载后检查跨实体不变量：
 * ISBN 全库唯一、借阅记录引用存在、未归还记录只关联正常状态对象、
 * 同一读者对同一图书最多一条未归还记录、图书库存等式成立。</p>
 */
public final class LibraryIntegrityValidator {

    private LibraryIntegrityValidator() {
    }

    /**
     * 校验图书、读者与借阅记录之间的全部一致性约束。
     *
     * @param bookRepository   图书仓储
     * @param readerRepository 读者仓储
     * @param recordRepository 借阅记录仓储
     * @throws DataAccessException 发现任意不一致时抛出，消息包含相关业务编号
     */
    public static void validate(BookRepository bookRepository,
                                ReaderRepository readerRepository,
                                BorrowRecordRepository recordRepository) {
        List<Book> books = bookRepository.findAll();
        List<Reader> readers = readerRepository.findAll();
        List<BorrowRecord> records = recordRepository.findAll();

        Map<String, Book> bookById = new HashMap<>();
        Map<String, String> isbnOwners = new HashMap<>();
        for (Book book : books) {
            bookById.put(book.getBookId(), book);
            if (book.getIsbn() != null) {
                String existingOwner = isbnOwners.putIfAbsent(book.getIsbn(), book.getBookId());
                if (existingOwner != null) {
                    throw new DataAccessException("数据一致性校验失败：图书 " + existingOwner
                            + " 与 " + book.getBookId() + " 使用了相同的 ISBN " + book.getIsbn());
                }
            }
        }

        Map<String, Reader> readerById = new HashMap<>();
        for (Reader reader : readers) {
            readerById.put(reader.getReaderId(), reader);
        }

        Set<String> activePairs = new HashSet<>();
        Map<String, Integer> activeCountsByBook = new HashMap<>();
        for (BorrowRecord record : records) {
            Book book = bookById.get(record.getBookId());
            if (book == null) {
                throw new DataAccessException("数据一致性校验失败：借阅记录 " + record.getRecordId()
                        + " 引用了不存在的图书 " + record.getBookId());
            }
            Reader reader = readerById.get(record.getReaderId());
            if (reader == null) {
                throw new DataAccessException("数据一致性校验失败：借阅记录 " + record.getRecordId()
                        + " 引用了不存在的读者 " + record.getReaderId());
            }
            if (!record.isReturned()) {
                if (!book.isActive()) {
                    throw new DataAccessException("数据一致性校验失败：未归还记录 " + record.getRecordId()
                            + " 引用了已删除的图书 " + book.getBookId());
                }
                if (!reader.isActive()) {
                    throw new DataAccessException("数据一致性校验失败：未归还记录 " + record.getRecordId()
                            + " 引用了已删除的读者 " + reader.getReaderId());
                }
                String pair = reader.getReaderId() + "|" + book.getBookId();
                if (!activePairs.add(pair)) {
                    throw new DataAccessException("数据一致性校验失败：读者 " + reader.getReaderId()
                            + " 对图书 " + book.getBookId() + " 存在多条未归还记录");
                }
                activeCountsByBook.merge(book.getBookId(), 1, Integer::sum);
            }
        }

        for (Book book : books) {
            int activeCount = activeCountsByBook.getOrDefault(book.getBookId(), 0);
            if (book.isActive()) {
                int expectedAvailable = book.getTotalCopies() - activeCount;
                if (book.getAvailableCopies() != expectedAvailable) {
                    throw new DataAccessException("数据一致性校验失败：图书 " + book.getBookId()
                            + " 的库存不一致，总册数 " + book.getTotalCopies() + "，未归还 " + activeCount
                            + "，可借册数应为 " + expectedAvailable + "，实际为 " + book.getAvailableCopies());
                }
            } else if (book.getAvailableCopies() != 0) {
                throw new DataAccessException("数据一致性校验失败：已删除图书 " + book.getBookId()
                        + " 的可借册数必须为 0，实际为 " + book.getAvailableCopies());
            }
        }
    }
}
