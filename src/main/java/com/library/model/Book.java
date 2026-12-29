package com.library.model;

import com.library.exception.ValidationException;
import com.library.util.ValidationUtils;

/**
 * 图书实体（按书目管理馆藏册数）。
 *
 * <p>封装图书字段与库存不变量：可借册数只能通过 {@link #borrowCopy()}、
 * {@link #returnCopy()}、{@link #updateInfo} 与 {@link #markDeleted(int)} 等领域行为改变。
 * 该类的公开方法返回副本，避免调用方绕过服务层直接修改仓储中的对象。</p>
 */
public final class Book {

    private final String bookId;
    private String isbn;
    private String title;
    private String author;
    private String category;
    private int totalCopies;
    private int availableCopies;
    private BookStatus status;

    /**
     * 创建一本新的在架图书，初始可借册数等于馆藏总册数。
     *
     * @param bookId       图书编号，格式为 B + 6 位数字
     * @param isbn         可选 ISBN，空串或 {@code null} 会被规范化为 {@code null}
     * @param title        书名
     * @param author       作者
     * @param category     分类
     * @param totalCopies  馆藏总册数，1-9999
     * @throws ValidationException 任一字段不合法时抛出
     */
    public Book(String bookId, String isbn, String title, String author, String category, int totalCopies) {
        this.bookId = ValidationUtils.requireId(bookId, "B", "图书编号");
        this.isbn = ValidationUtils.normalizeIsbn(isbn);
        this.title = ValidationUtils.requireText(title, "书名", 100);
        this.author = ValidationUtils.requireText(author, "作者", 50);
        this.category = ValidationUtils.requireText(category, "分类", 30);
        ValidationUtils.requireIntInRange(totalCopies, "馆藏总册数", 1, 9999);
        this.totalCopies = totalCopies;
        this.availableCopies = totalCopies;
        this.status = BookStatus.ACTIVE;
    }

    private Book(String bookId, String isbn, String title, String author, String category,
                 int totalCopies, int availableCopies, BookStatus status) {
        this.bookId = ValidationUtils.requireId(bookId, "B", "图书编号");
        this.isbn = ValidationUtils.normalizeIsbn(isbn);
        this.title = ValidationUtils.requireText(title, "书名", 100);
        this.author = ValidationUtils.requireText(author, "作者", 50);
        this.category = ValidationUtils.requireText(category, "分类", 30);
        ValidationUtils.requireIntInRange(totalCopies, "馆藏总册数", 1, 9999);
        ValidationUtils.requireIntInRange(availableCopies, "可借册数", 0, totalCopies);
        if (status == null) {
            throw new ValidationException("图书状态不能为空");
        }
        this.totalCopies = totalCopies;
        this.availableCopies = availableCopies;
        this.status = status;
    }

    /**
     * 从持久化数据恢复图书对象（包含状态与库存快照）。
     *
     * <p>跨实体一致性由 {@code LibraryIntegrityValidator} 在全部文件加载后统一校验。</p>
     *
     * @param bookId          图书编号
     * @param isbn            可选 ISBN
     * @param title           书名
     * @param author          作者
     * @param category        分类
     * @param totalCopies     馆藏总册数
     * @param availableCopies 可借册数
     * @param status          图书状态
     * @return 恢复的图书对象
     * @throws ValidationException 字段不合法时抛出
     */
    public static Book restore(String bookId, String isbn, String title, String author, String category,
                               int totalCopies, int availableCopies, BookStatus status) {
        return new Book(bookId, isbn, title, author, category, totalCopies, availableCopies, status);
    }

    /**
     * 修改图书基本信息与馆藏总册数，并重算可借册数。
     *
     * @param isbn            新 ISBN（已规范化或原始值均可）
     * @param title           新书名
     * @param author          新作者
     * @param category        新分类
     * @param newTotalCopies  新馆藏总册数
     * @param activeLoanCount 当前未归还借阅数，必须不小于 0 且不大于新总册数
     * @throws ValidationException    字段不合法时抛出
     * @throws IllegalArgumentException 图书已删除或新总册数低于未归还数时抛出
     */
    public void updateInfo(String isbn, String title, String author, String category,
                           int newTotalCopies, int activeLoanCount) {
        ensureActive();
        if (activeLoanCount < 0) {
            throw new IllegalArgumentException("未归还借阅数不能为负数");
        }
        String normalizedIsbn = ValidationUtils.normalizeIsbn(isbn);
        String normalizedTitle = ValidationUtils.requireText(title, "书名", 100);
        String normalizedAuthor = ValidationUtils.requireText(author, "作者", 50);
        String normalizedCategory = ValidationUtils.requireText(category, "分类", 30);
        ValidationUtils.requireIntInRange(newTotalCopies, "馆藏总册数", 1, 9999);
        if (newTotalCopies < activeLoanCount) {
            throw new IllegalArgumentException("馆藏总册数不能低于当前未归还数量");
        }
        this.isbn = normalizedIsbn;
        this.title = normalizedTitle;
        this.author = normalizedAuthor;
        this.category = normalizedCategory;
        this.totalCopies = newTotalCopies;
        this.availableCopies = newTotalCopies - activeLoanCount;
    }

    /**
     * 借出一册：可借册数减一。
     *
     * @throws IllegalArgumentException 图书已删除或无可借库存时抛出
     */
    public void borrowCopy() {
        ensureActive();
        if (availableCopies <= 0) {
            throw new IllegalArgumentException("图书无可借库存，无法借出");
        }
        availableCopies--;
    }

    /**
     * 归还一册：可借册数加一。
     *
     * @throws IllegalArgumentException 图书已删除或库存将超过总册数时抛出
     */
    public void returnCopy() {
        ensureActive();
        if (availableCopies >= totalCopies) {
            throw new IllegalArgumentException("可借册数已等于馆藏总册数，归还数据异常");
        }
        availableCopies++;
    }

    /**
     * 逻辑删除图书：状态置为 {@code DELETED} 且可借册数置 0。
     *
     * @param activeLoanCount 当前未归还借阅数，必须为 0
     * @throws IllegalArgumentException 图书已删除或仍存在未归还借阅时抛出
     */
    public void markDeleted(int activeLoanCount) {
        ensureActive();
        if (activeLoanCount != 0) {
            throw new IllegalArgumentException("存在未归还借阅时不能删除图书");
        }
        status = BookStatus.DELETED;
        availableCopies = 0;
    }

    /**
     * 判断图书是否处于在架状态。
     *
     * @return 状态为 {@code ACTIVE} 时返回 {@code true}
     */
    public boolean isActive() {
        return status == BookStatus.ACTIVE;
    }

    /**
     * 返回当前图书的深拷贝副本。
     *
     * @return 字段完全相同的副本
     */
    public Book copy() {
        return new Book(bookId, isbn, title, author, category, totalCopies, availableCopies, status);
    }

    private void ensureActive() {
        if (status != BookStatus.ACTIVE) {
            throw new IllegalArgumentException("已删除的图书不能执行该操作");
        }
    }

    public String getBookId() {
        return bookId;
    }

    public String getIsbn() {
        return isbn;
    }

    public String getTitle() {
        return title;
    }

    public String getAuthor() {
        return author;
    }

    public String getCategory() {
        return category;
    }

    public int getTotalCopies() {
        return totalCopies;
    }

    public int getAvailableCopies() {
        return availableCopies;
    }

    public BookStatus getStatus() {
        return status;
    }
}
