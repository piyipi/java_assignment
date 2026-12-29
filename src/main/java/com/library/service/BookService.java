package com.library.service;

import com.library.exception.BusinessException;
import com.library.exception.ValidationException;
import com.library.model.Book;
import com.library.model.BookSearchCriteria;
import com.library.model.BorrowRecord;
import com.library.repository.BookRepository;
import com.library.repository.BorrowRecordRepository;
import com.library.repository.FileCommitCoordinator;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;

/**
 * 图书管理业务服务。
 *
 * <p>负责图书新增、修改、逻辑删除、组合查询、ISBN 唯一性、馆藏总数约束与保存失败回滚。
 * 所有写操作在返回成功前必须已持久化；任意保存异常都会恢复操作前的内存快照。</p>
 */
public final class BookService {

    private static final int MAX_TOTAL_COPIES = 9999;

    private final BookRepository bookRepository;
    private final BorrowRecordRepository recordRepository;
    private final FileCommitCoordinator commitCoordinator;

    /**
     * 创建图书服务。
     *
     * @param bookRepository   图书仓储
     * @param recordRepository 借阅记录仓储（用于统计未归还数量）
     * @param commitCoordinator 文件保存协调器
     */
    public BookService(BookRepository bookRepository,
                       BorrowRecordRepository recordRepository,
                       FileCommitCoordinator commitCoordinator) {
        this.bookRepository = Objects.requireNonNull(bookRepository, "图书仓储不能为空");
        this.recordRepository = Objects.requireNonNull(recordRepository, "借阅记录仓储不能为空");
        this.commitCoordinator = Objects.requireNonNull(commitCoordinator, "保存协调器不能为空");
    }

    /**
     * 查询全部在架图书，按图书编号升序排列。
     *
     * @return 在架图书副本列表
     */
    public List<Book> listActiveBooks() {
        return searchBooks(BookSearchCriteria.empty());
    }

    /**
     * 按组合条件查询在架图书；所有非空条件同时满足，结果按图书编号升序排列。
     *
     * @param criteria 查询条件，不能为 {@code null}
     * @return 匹配的图书副本列表
     */
    public List<Book> searchBooks(BookSearchCriteria criteria) {
        Objects.requireNonNull(criteria, "查询条件不能为空");
        String keyword = criteria.keyword().toLowerCase(Locale.ROOT);
        String category = criteria.category().toLowerCase(Locale.ROOT);
        List<Book> result = new ArrayList<>();
        for (Book book : bookRepository.findAll()) {
            if (!book.isActive()) {
                continue;
            }
            if (!keyword.isEmpty() && !matchesKeyword(book, keyword)) {
                continue;
            }
            if (!category.isEmpty() && !book.getCategory().toLowerCase(Locale.ROOT).equals(category)) {
                continue;
            }
            if (criteria.availableOnly() && book.getAvailableCopies() <= 0) {
                continue;
            }
            result.add(book);
        }
        return List.copyOf(result);
    }

    /**
     * 按编号获取在架图书，供管理员查看或修改前读取当前值。
     *
     * @param bookId 图书编号
     * @return 在架图书副本
     * @throws BusinessException 编号为空、图书不存在或已删除时抛出
     */
    public Book getActiveBook(String bookId) {
        return requireActiveBook(bookId);
    }

    /**
     * 查找图书（包含已逻辑删除），仅用于历史借阅记录展示与追溯。
     *
     * @param bookId 图书编号
     * @return 图书副本，编号为空或不存在时返回空
     */
    public Optional<Book> findBookIncludingDeleted(String bookId) {
        String normalized = normalizeId(bookId);
        if (normalized.isEmpty()) {
            return Optional.empty();
        }
        return bookRepository.findById(normalized);
    }

    /**
     * 新增在架图书。
     *
     * @param isbn        可选 ISBN，空值表示不填写
     * @param title       书名
     * @param author      作者
     * @param category    分类
     * @param totalCopies 馆藏总册数（1-9999）
     * @return 新增后的图书副本
     * @throws ValidationException 字段不合法时抛出
     * @throws BusinessException   ISBN 与其全部图书（含已删除）重复时抛出
     */
    public Book addBook(String isbn, String title, String author, String category, int totalCopies) {
        List<Book> booksBefore = bookRepository.snapshot();
        try {
            String bookId = bookRepository.nextId();
            Book book = new Book(bookId, isbn, title, author, category, totalCopies);
            ensureUniqueIsbn(book.getIsbn(), null);
            bookRepository.put(book);
            commitCoordinator.commit(List.of(bookRepository.prepareWrite()));
            return book.copy();
        } catch (RuntimeException e) {
            bookRepository.restore(booksBefore);
            throw e;
        }
    }

    /**
     * 修改在架图书信息与馆藏总册数，并按未归还数量重算可借册数。
     *
     * @param bookId      图书编号
     * @param isbn        新 ISBN
     * @param title       新书名
     * @param author      新作者
     * @param category    新分类
     * @param totalCopies 新馆藏总册数
     * @return 修改后的图书副本
     * @throws ValidationException 字段不合法时抛出
     * @throws BusinessException   图书不存在或已删除、ISBN 重复、总数低于未归还数时抛出
     */
    public Book updateBook(String bookId, String isbn, String title, String author,
                           String category, int totalCopies) {
        List<Book> booksBefore = bookRepository.snapshot();
        try {
            Book existing = requireActiveBook(bookId);
            int activeLoans = activeLoanCount(existing.getBookId());
            if (totalCopies < 1 || totalCopies > MAX_TOTAL_COPIES) {
                throw new ValidationException("馆藏总册数必须在 1 到 9999 之间");
            }
            if (totalCopies < activeLoans) {
                throw new BusinessException("修改失败：图书 " + existing.getBookId()
                        + " 当前有 " + activeLoans + " 本未归还，馆藏总册数不能少于 " + activeLoans);
            }
            Book updated = existing.copy();
            updated.updateInfo(isbn, title, author, category, totalCopies, activeLoans);
            ensureUniqueIsbn(updated.getIsbn(), updated.getBookId());
            bookRepository.put(updated);
            commitCoordinator.commit(List.of(bookRepository.prepareWrite()));
            return updated.copy();
        } catch (RuntimeException e) {
            bookRepository.restore(booksBefore);
            throw e;
        }
    }

    /**
     * 逻辑删除在架图书；存在未归还借阅时拒绝删除。
     *
     * @param bookId 图书编号
     * @throws BusinessException 图书不存在、已删除或仍有未归还借阅时抛出
     */
    public void deleteBook(String bookId) {
        List<Book> booksBefore = bookRepository.snapshot();
        try {
            Book existing = requireActiveBook(bookId);
            int activeLoans = activeLoanCount(existing.getBookId());
            if (activeLoans > 0) {
                throw new BusinessException("删除失败：图书 " + existing.getBookId() + "《"
                        + existing.getTitle() + "》仍有 " + activeLoans + " 本未归还，不能删除");
            }
            Book deleted = existing.copy();
            deleted.markDeleted(0);
            bookRepository.put(deleted);
            commitCoordinator.commit(List.of(bookRepository.prepareWrite()));
        } catch (RuntimeException e) {
            bookRepository.restore(booksBefore);
            throw e;
        }
    }

    private Book requireActiveBook(String bookId) {
        String normalized = normalizeId(bookId);
        if (normalized.isEmpty()) {
            throw new BusinessException("图书编号不能为空");
        }
        Book book = bookRepository.findById(normalized)
                .orElseThrow(() -> new BusinessException("图书不存在：" + normalized));
        if (!book.isActive()) {
            throw new BusinessException("图书已删除，无法操作：" + normalized);
        }
        return book;
    }

    private void ensureUniqueIsbn(String isbn, String excludeBookId) {
        if (isbn == null) {
            return;
        }
        for (Book other : bookRepository.findAll()) {
            if (!other.getBookId().equals(excludeBookId) && isbn.equals(other.getIsbn())) {
                throw new BusinessException("ISBN 已存在：" + isbn + "（已由图书 "
                        + other.getBookId() + " 使用，已删除图书同样占用 ISBN）");
            }
        }
    }

    private int activeLoanCount(String bookId) {
        int count = 0;
        for (BorrowRecord record : recordRepository.findAll()) {
            if (!record.isReturned() && record.getBookId().equals(bookId)) {
                count++;
            }
        }
        return count;
    }

    private static boolean matchesKeyword(Book book, String lowerKeyword) {
        if (book.getTitle().toLowerCase(Locale.ROOT).contains(lowerKeyword)) {
            return true;
        }
        if (book.getAuthor().toLowerCase(Locale.ROOT).contains(lowerKeyword)) {
            return true;
        }
        if (book.getCategory().toLowerCase(Locale.ROOT).contains(lowerKeyword)) {
            return true;
        }
        return book.getIsbn() != null && book.getIsbn().toLowerCase(Locale.ROOT).contains(lowerKeyword);
    }

    private static String normalizeId(String id) {
        return id == null ? "" : id.trim();
    }
}
