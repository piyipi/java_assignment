package com.library.service;

import com.library.config.BusinessRules;
import com.library.exception.BusinessException;
import com.library.model.Book;
import com.library.model.BorrowRecord;
import com.library.model.BorrowStatus;
import com.library.model.Reader;
import com.library.repository.BookRepository;
import com.library.repository.BorrowRecordRepository;
import com.library.repository.FileCommitCoordinator;
import com.library.repository.ReaderRepository;

import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * 借阅与归还业务服务。
 *
 * <p>借书与还书都会同时影响图书库存和借阅记录两个文件，因此每次写操作先把两个仓储的
 * 待写入内容作为一个保存单元提交；任一步失败时恢复两个仓储的内存快照，并依赖保存协调器
 * 保证磁盘回滚到操作前状态。</p>
 */
public final class BorrowService {

    private final BookRepository bookRepository;
    private final ReaderRepository readerRepository;
    private final BorrowRecordRepository recordRepository;
    private final BusinessRules rules;
    private final Clock clock;
    private final FileCommitCoordinator commitCoordinator;

    /**
     * 创建借阅服务。
     *
     * @param bookRepository    图书仓储
     * @param readerRepository  读者仓储
     * @param recordRepository  借阅记录仓储
     * @param rules             业务规则配置
     * @param clock             业务时钟
     * @param commitCoordinator 文件保存协调器
     */
    public BorrowService(BookRepository bookRepository,
                         ReaderRepository readerRepository,
                         BorrowRecordRepository recordRepository,
                         BusinessRules rules,
                         Clock clock,
                         FileCommitCoordinator commitCoordinator) {
        this.bookRepository = Objects.requireNonNull(bookRepository, "图书仓储不能为空");
        this.readerRepository = Objects.requireNonNull(readerRepository, "读者仓储不能为空");
        this.recordRepository = Objects.requireNonNull(recordRepository, "借阅记录仓储不能为空");
        this.rules = Objects.requireNonNull(rules, "业务规则不能为空");
        this.clock = Objects.requireNonNull(clock, "时钟不能为空");
        this.commitCoordinator = Objects.requireNonNull(commitCoordinator, "保存协调器不能为空");
    }

    /**
     * 为读者办理借书。
     *
     * <p>按固定顺序校验：读者有效、图书有效、无重复未归还借阅、读者无逾期未还记录、
     * 未达到同时借阅上限、图书有可借库存。全部通过后生成记录、库存减一，并持久化两个文件。</p>
     *
     * @param readerId 读者编号
     * @param bookId   图书编号
     * @return 新生成的借阅记录副本
     * @throws BusinessException 任意借阅规则不满足时抛出
     */
    public BorrowRecord borrowBook(String readerId, String bookId) {
        String normalizedReaderId = normalizeId(readerId);
        if (normalizedReaderId.isEmpty()) {
            throw new BusinessException("借阅失败：读者编号不能为空");
        }
        Reader reader = readerRepository.findById(normalizedReaderId)
                .orElseThrow(() -> new BusinessException("借阅失败：读者不存在：" + normalizedReaderId));
        if (!reader.isActive()) {
            throw new BusinessException("借阅失败：读者已删除，不能借阅：" + normalizedReaderId);
        }

        String normalizedBookId = normalizeId(bookId);
        if (normalizedBookId.isEmpty()) {
            throw new BusinessException("借阅失败：图书编号不能为空");
        }
        Book book = bookRepository.findById(normalizedBookId)
                .orElseThrow(() -> new BusinessException("借阅失败：图书不存在：" + normalizedBookId));
        if (!book.isActive()) {
            throw new BusinessException("借阅失败：图书已删除，不能借阅：" + normalizedBookId);
        }

        LocalDateTime now = LocalDateTime.now(clock).withNano(0);
        LocalDate today = now.toLocalDate();
        List<BorrowRecord> allRecords = recordRepository.findAll();

        for (BorrowRecord record : allRecords) {
            if (!record.isReturned() && record.getReaderId().equals(normalizedReaderId)
                    && record.getBookId().equals(normalizedBookId)) {
                throw new BusinessException("借阅失败：读者 " + normalizedReaderId + " 已借阅《"
                        + book.getTitle() + "》（" + normalizedBookId + "）且尚未归还");
            }
        }

        int activeCount = 0;
        for (BorrowRecord record : allRecords) {
            if (record.isReturned() || !record.getReaderId().equals(normalizedReaderId)) {
                continue;
            }
            if (record.isOverdue(today)) {
                throw new BusinessException("借阅失败：读者 " + normalizedReaderId + " 存在逾期未还记录（"
                        + record.getRecordId() + "，图书 " + record.getBookId() + "），请先归还后再借阅");
            }
            activeCount++;
        }

        if (activeCount >= rules.maxActiveLoans()) {
            throw new BusinessException("借阅失败：读者 " + normalizedReaderId + " 当前未归还 " + activeCount
                    + " 本，已达到借阅上限 " + rules.maxActiveLoans() + " 本");
        }
        if (book.getAvailableCopies() <= 0) {
            throw new BusinessException("借阅失败：图书《" + book.getTitle() + "》（" + normalizedBookId
                    + "）当前无可借库存");
        }

        List<Book> booksBefore = bookRepository.snapshot();
        List<BorrowRecord> recordsBefore = recordRepository.snapshot();
        try {
            String recordId = recordRepository.nextId();
            BorrowRecord record = new BorrowRecord(
                    recordId, normalizedBookId, normalizedReaderId, now, today.plusDays(rules.loanPeriodDays()));
            Book updatedBook = book.copy();
            updatedBook.borrowCopy();
            bookRepository.put(updatedBook);
            recordRepository.put(record);
            commitCoordinator.commit(List.of(bookRepository.prepareWrite(), recordRepository.prepareWrite()));
            return record.copy();
        } catch (RuntimeException e) {
            bookRepository.restore(booksBefore);
            recordRepository.restore(recordsBefore);
            throw e;
        }
    }

    /**
     * 管理员办理还书。
     *
     * @param recordId 借阅记录编号
     * @return 归还后的借阅记录副本（包含固化后的逾期天数与罚款）
     * @throws BusinessException 记录不存在、已归还或当前时间早于借出时间时抛出
     */
    public BorrowRecord returnBook(String recordId) {
        return returnBookInternal(recordId, null);
    }

    /**
     * 读者归还本人的图书。
     *
     * @param actingReaderId 当前读者编号
     * @param recordId       借阅记录编号
     * @return 归还后的借阅记录副本
     * @throws BusinessException 记录不存在、已归还、不属于当前读者或当前时间早于借出时间时抛出
     */
    public BorrowRecord returnBookForReader(String actingReaderId, String recordId) {
        String actor = normalizeId(actingReaderId);
        if (actor.isEmpty()) {
            throw new BusinessException("归还失败：读者编号不能为空");
        }
        return returnBookInternal(recordId, actor);
    }

    private BorrowRecord returnBookInternal(String recordId, String requiredReaderId) {
        String normalizedRecordId = normalizeId(recordId);
        if (normalizedRecordId.isEmpty()) {
            throw new BusinessException("归还失败：借阅记录编号不能为空");
        }
        BorrowRecord existing = recordRepository.findById(normalizedRecordId)
                .orElseThrow(() -> new BusinessException("归还失败：借阅记录不存在：" + normalizedRecordId));
        if (existing.isReturned()) {
            throw new BusinessException("归还失败：借阅记录 " + normalizedRecordId + " 已经归还，不能重复归还");
        }
        if (requiredReaderId != null && !existing.getReaderId().equals(requiredReaderId)) {
            throw new BusinessException("归还失败：不能归还其他读者的借阅记录 " + normalizedRecordId);
        }
        Book book = bookRepository.findById(existing.getBookId())
                .orElseThrow(() -> new BusinessException("归还失败：借阅记录关联的图书不存在："
                        + existing.getBookId()));
        if (!book.isActive()) {
            throw new BusinessException("归还失败：借阅记录关联的图书已删除，数据异常：" + existing.getBookId());
        }

        LocalDateTime returnAt = LocalDateTime.now(clock).withNano(0);
        if (returnAt.isBefore(existing.getBorrowedAt())) {
            throw new BusinessException("归还失败：当前时间早于借出时间，无法归还记录 " + normalizedRecordId);
        }

        List<Book> booksBefore = bookRepository.snapshot();
        List<BorrowRecord> recordsBefore = recordRepository.snapshot();
        try {
            BorrowRecord updatedRecord = existing.copy();
            updatedRecord.markReturned(returnAt, rules.dailyFineRate());
            Book updatedBook = book.copy();
            updatedBook.returnCopy();
            bookRepository.put(updatedBook);
            recordRepository.put(updatedRecord);
            commitCoordinator.commit(List.of(bookRepository.prepareWrite(), recordRepository.prepareWrite()));
            return updatedRecord.copy();
        } catch (RuntimeException e) {
            bookRepository.restore(booksBefore);
            recordRepository.restore(recordsBefore);
            throw e;
        }
    }

    /**
     * 查询全部借阅记录，按记录编号升序排列。
     *
     * @return 借阅记录副本列表
     */
    public List<BorrowRecord> listAllRecords() {
        return recordRepository.findAll();
    }

    /**
     * 按读者、图书和派生状态组合筛选借阅记录，所有非空条件同时满足。
     *
     * @param readerId 读者编号过滤，空或 {@code null} 表示不过滤
     * @param bookId   图书编号过滤，空或 {@code null} 表示不过滤
     * @param status   派生状态过滤，{@code null} 表示全部状态
     * @return 匹配的借阅记录副本列表，按记录编号升序排列
     */
    public List<BorrowRecord> searchRecords(String readerId, String bookId, BorrowStatus status) {
        String readerFilter = normalizeId(readerId);
        String bookFilter = normalizeId(bookId);
        LocalDate today = LocalDate.now(clock);
        List<BorrowRecord> result = new ArrayList<>();
        for (BorrowRecord record : recordRepository.findAll()) {
            if (!readerFilter.isEmpty() && !record.getReaderId().equals(readerFilter)) {
                continue;
            }
            if (!bookFilter.isEmpty() && !record.getBookId().equals(bookFilter)) {
                continue;
            }
            if (status != null && record.statusOn(today) != status) {
                continue;
            }
            result.add(record);
        }
        return List.copyOf(result);
    }

    /**
     * 查询某读者全部未归还记录（含借阅中与逾期未还），按记录编号升序排列。
     *
     * @param readerId 读者编号
     * @return 未归还记录副本列表
     */
    public List<BorrowRecord> listCurrentLoans(String readerId) {
        String normalizedReaderId = normalizeId(readerId);
        List<BorrowRecord> result = new ArrayList<>();
        for (BorrowRecord record : recordRepository.findAll()) {
            if (!record.isReturned() && record.getReaderId().equals(normalizedReaderId)) {
                result.add(record);
            }
        }
        return List.copyOf(result);
    }

    /**
     * 查询某读者的全部历史借阅记录（含已归还），按记录编号升序排列。
     *
     * @param readerId 读者编号
     * @return 历史记录副本列表
     */
    public List<BorrowRecord> listReaderHistory(String readerId) {
        String normalizedReaderId = normalizeId(readerId);
        List<BorrowRecord> result = new ArrayList<>();
        for (BorrowRecord record : recordRepository.findAll()) {
            if (record.getReaderId().equals(normalizedReaderId)) {
                result.add(record);
            }
        }
        return List.copyOf(result);
    }

    private static String normalizeId(String id) {
        return id == null ? "" : id.trim();
    }
}
