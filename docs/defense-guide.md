# 图书馆管理系统 答辩准备与自学指南

> 适用对象：熟悉 C++ / C# 与面向对象、但没有学过 Java 的项目负责人。
> 用法：先通读第 1、2 节建立全局印象，再用第 3、4 节对照源码理解，第 6 节照着跑一遍，最后用第 5 节自测。
> 说明：本指南按仓库当前源码编写，类名、方法名、菜单编号、提示文案、默认值、公式均以代码为准；正式设计说明另见 [设计文档](design.md)。截至 2026-12-29，仓库包含 18 个测试类（共 141 个测试）和 2 个测试夹具；实际执行 `mvn clean test` 的结果为 141 通过、0 失败、0 错误、0 跳过，`mvn clean package` 构建成功。答辩前仍建议你亲手再执行一次并核对输出。

---
## 1. 一页速查（Cheat Sheet）
### 1.1 一句话项目简介

一个用 **Java 17 + Maven、纯 JDK（零运行时第三方依赖）** 实现的单机中文控制台**图书馆管理系统**：管理员与读者通过菜单完成图书/读者管理、借书、还书、逾期与罚款计算，全部数据以 **UTF-8 CSV** 持久化，启动时全量校验，写操作立即落盘且失败可回滚。
### 1.2 五个关键设计点（答辩优先讲这五点）
1. **分层与构造器注入**：依赖方向 `ui → service → repository → model`，`Main` 是唯一组装入口；所有服务通过构造器拿到仓储、`Clock`、`FileCommitCoordinator`，没有静态可变全局状态。
2. **领域模型封装不变量**：`Book`、`Reader`、`BorrowRecord` 的字段私有，库存/归还/删除只能通过 `borrowCopy()`、`returnCopy()`、`updateInfo()`、`markDeleted()`、`markReturned()` 等领域方法改变；仓储与服务对外只给副本。
3. **业务时间可注入、历史结果可固化**：业务代码不直接 `LocalDate.now()` 无参调用，而是 `LocalDate.now(clock)` / `LocalDateTime.now(clock)`；`BorrowRecord` 不持久化状态，状态由 `returnedAt`、`dueDate`、当天日期派生；`dueDate` 在借出时写入，`overdueDays` 与 `fine` 在归还时固化，改配置不回溯。
4. **多文件保存单元 + 内存快照回滚**：借书/还书同时影响图书和借阅记录两个 CSV，`CsvFileTransaction` 先把所有文件写入同目录 `.tmp`，再备份 `.bak`，最后逐个原子替换；任一步失败按相反方向回滚已替换文件并删除新文件；服务层在操作前 `snapshot()`，异常时 `restore()` 内存。
5. **启动全量校验 + 受控异常**：三个 CSV 先各自做表头/行级校验，再由 `LibraryIntegrityValidator` 做跨实体不变量校验；输入错误用 `ValidationException`，业务冲突用 `BusinessException`，文件/一致性问题用 `DataAccessException`，UI 统一转成中文提示，不向用户打印堆栈。
### 1.3 数字、公式与默认值
| 项目 | 值 / 公式 | 代码位置 |
|---|---|---|
| 每位读者最多同时未归还 | 默认 **5** 本，合法范围 1–100（配置 `borrow.max-active`） | `BusinessRules.DEFAULT_MAX_ACTIVE_LOANS`、`config/library.properties` |
| 借阅期限 | 默认 **30** 天，合法范围 1–365（配置 `loan.period-days`） | `BusinessRules.DEFAULT_LOAN_PERIOD_DAYS` |
| 每日罚款 | 默认 **0.50 元/天**，≥ 0 且最多 2 位小数（配置 `fine.daily-rate`） | `BusinessRules.DEFAULT_DAILY_FINE_RATE` |
| 应还日期 `dueDate` | `borrowedAt.toLocalDate().plusDays(loanPeriodDays)` | `BorrowService.borrowBook` |
| 到期日边界 | **到期日当天仍算正常**：`today > dueDate` 才算逾期（`LocalDate.isAfter` 严格大于） | `BorrowRecord.isOverdue` / `statusOn` |
| 归还时逾期天数 | `overdueDays = max(0, ChronoUnit.DAYS.between(dueDate, returnAt.toLocalDate()))` | `BorrowRecord.markReturned`、`calculateOverdueDays` |
| 归还时罚款 | `fine = dailyFineRate × overdueDays`，`setScale(2, RoundingMode.HALF_UP)` | `BorrowRecord.markReturned` |
| 未归还时界面显示 | 逾期天数实时算 `max(0, DAYS.between(dueDate, today))`；罚款显示 `-`，不写回文件 | `BorrowRecord.overdueDaysOn`、`ViewFormatter.formatRecords` |
| 库存等式 | 对 `ACTIVE` 图书：`availableCopies = totalCopies − 该图书未归还记录数`；新增时 `availableCopies = totalCopies`；逻辑删除时 `availableCopies = 0` 且不得有未归还记录（保留 `totalCopies`） | `Book`、`LibraryIntegrityValidator` |
| 馆藏总数 | 1–9999；修改时不得小于当前未归还数 | `Book`、`BookService.updateBook` |
| 借阅上限边界 | 未归还数 `>= maxActiveLoans` 时拒绝（第 5 本成功、第 6 本失败） | `BorrowService.borrowBook` |
| 罚款示例 | 借 2026-01-01 → 应还 2026-01-31；01-31 还：0 天 / 0.00 元；02-01 还：1 天 / 0.50 元；02-03 还：3 天 / 1.50 元 | 由公式推导 |
| 编号格式 | 图书 `B` + 6 位数字、读者 `R` + 6 位数字、借阅记录 `BR` + 6 位数字；按全部记录（含已删除）最大后缀 + 1；上限 999999 | `IdGenerator.nextId`、`ValidationUtils.requireId` |
| 退出码 | `0` 正常退出/EOF；`1` 启动/配置/数据/未预期错误；`2` 命令行参数错误 | `Main.run` |

配置生效范围（AGENTS.md 2.4）：`borrow.max-active` 在每次借书时按当时配置校验；`loan.period-days` 只影响之后新借阅的 `dueDate`；`fine.daily-rate` 在归还时按当时生效的配置计算并固化，已归还记录的 `overdueDays`、`fine` 永不重算（当前 CSV 不保存费率快照）。
### 1.4 架构一行说 + 默认数据文件
```text
ui（ConsoleApp / AdminMenu / ReaderMenu / InputReader / ConsoleIO / ViewFormatter）
  → service（BookService / ReaderService / BorrowService / LibraryIntegrityValidator）
    → repository（BookRepository 等接口 + Csv*Repository / CsvFileTransaction / CsvUtils）
      → model（Book / Reader / BorrowRecord / 状态枚举 / 查询条件 record）
Main 负责把 config、repository、service、ui 按顺序组装起来。
```

| 文件（默认目录 `data/`） | 表头（必须完全一致） |
|---|---|
| `books.csv` | `book_id,isbn,title,author,category,total_copies,available_copies,status` |
| `readers.csv` | `reader_id,name,phone,email,status,registered_date` |
| `borrow-records.csv` | `record_id,book_id,reader_id,borrowed_at,due_date,returned_at,overdue_days,fine` |

格式：UTF-8 无 BOM、`\n` 换行；日期 `yyyy-MM-dd`；时间 `yyyy-MM-dd'T'HH:mm:ss`；金额固定 2 位小数；枚举写 `ACTIVE` / `DELETED`；可空字段 `isbn`、`email`、未归还的 `returned_at` 写空字符串。
### 1.5 常用命令
```bash
mvn clean compile
mvn clean test
mvn clean package
java -jar target/library-management-system.jar
java -jar target/library-management-system.jar --data-dir data-demo
```

- 产物：`target/library-management-system.jar`，`Main-Class` 为 `com.library.Main`，`finalName` 为 `library-management-system`。
- 只支持一个可选参数 `--data-dir <目录>`；相对路径相对于**当前工作目录**；配置文件默认位置也是当前工作目录下的 `config/library.properties`。
- 配置键：`borrow.max-active=5`、`loan.period-days=30`、`fine.daily-rate=0.50`。配置文件可缺失（用默认值），存在则逐项覆盖；未知键、非数字、越界、负数、超过 2 位小数都会启动失败。

---
## 2. 项目讲解稿（30 秒 / 2 分钟 / 5 分钟）
> 下面是口语稿，按自己的语速练。不要背出代码里没有的东西；被问到测试时，按你实际运行的结果回答。
### 2.1 30 秒版
“我做的题目是图书馆管理系统，用 Java 17 和 Maven 写成一个单机控制台程序，不使用数据库，也不引入任何运行时第三方库。管理员可以管理图书和读者、办理借书还书、查询借阅记录；读者可以查书、借书、还书、看自己的当前借阅和历史记录。所有数据保存在三个 CSV 文件里，每次操作立即落盘，启动时校验数据一致性。设计上我重点处理了三件事：一是借书和还书同时改库存和借阅记录，必须保证两个文件一起成功或一起回滚；二是逾期天数和罚款的计算边界，比如到期日当天归还不罚款；三是把业务规则和界面、文件读写分开，用构造器注入依赖，业务时间通过可注入的 Clock 获取，方便测试。”
### 2.2 2 分钟版
“这个项目是课程设计里难度较高的一题，需求包括图书管理、读者管理、借阅归还、逾期处理、借阅记录追踪、文件持久化和中文控制台交互。我采用分层结构：`ui` 只负责菜单、输入和展示；`service` 负责业务规则和跨实体流程；`repository` 负责 CSV 的加载、校验和保存；`model` 负责实体和它自己的不变量；`Main` 负责解析参数、加载配置、组装依赖。

业务上有几个关键点。第一，图书有 `totalCopies` 和 `availableCopies`，每次借出减一、归还加一，库存必须始终等于‘总册数减未归还记录数’。第二，借书按固定顺序校验：读者存在且正常、图书存在且在架、该读者没有重复借同一本、没有逾期未还记录、未达到同时借阅上限、图书还有库存。第三，借阅状态不存进文件，而是由 `returnedAt`、`dueDate` 和当天日期派生：已归还、逾期未还、借阅中。到期日当天不算逾期，次日才算逾期 1 天。归还时才计算并固化逾期天数和罚款，罚款等于每日罚款乘逾期天数，保留两位小数、四舍五入；这样以后改配置不会重算历史记录。

持久化方面，三个 CSV 文件有固定表头，字段按 RFC 4180 规则转义。启动时先逐行解析、再检查跨文件不变量，比如 ISBN 全库唯一、未归还记录不能引用已删除的图书或读者、库存等式成立；任何问题都会给出包含文件路径和行号的错误并以退出码 1 退出，不会用空数据覆盖原文件。保存时采用‘写临时文件、备份原文件、原子替换’三步，多个文件作为一个保存单元，失败会回滚磁盘，同时服务层恢复操作前的内存快照。

界面层所有输入按行读取再解析，非法输入只提示并重试，不会崩溃；输入结束（EOF）时正常退出。整个项目没有数据库、没有网络、没有图形界面，角色选择只是流程模拟，不是安全认证。”
### 2.3 5 分钟版（结构化口播）
1. **开场与范围（约 40 秒）**
   “我做的是图书馆管理系统，对应课程设计题目第 1 题。运行形态是单机中文控制台，技术栈是 Java 17、Maven、JUnit 5，运行时零第三方依赖，数据存 UTF-8 CSV。范围包括图书新增/修改/逻辑删除/组合查询，读者注册/修改/逻辑删除/查询，借书、还书、逾期与罚款、库存同步，管理员和读者两端记录查询，以及重启后的数据恢复。明确没做数据库、Web、图形界面、登录密码、预约续借、罚款支付、并发和网络服务。”
2. **架构与依赖注入（约 50 秒）**
   “代码按 `config`、`model`、`repository`、`service`、`ui`、`exception`、`util` 分包，依赖方向是 `ui → service → repository → model`，`Main` 负责组装。比如 `BorrowService` 的构造器接收三个仓储、`BusinessRules`、`Clock` 和 `FileCommitCoordinator`，它不直接 `new` 任何东西，也不知道 CSV 的临时文件细节；`FileCommitCoordinator` 是接口，默认实现是 `CsvFileTransaction`。”
3. **领域模型（约 50 秒）**
   “`Book` 的 `bookId` 不可变，`availableCopies` 没有 setter，只能通过 `borrowCopy`、`returnCopy`、`updateInfo`、`markDeleted` 改；`Reader` 类似。`BorrowRecord` 不保存状态字段，`statusOn(today)` 根据 `returnedAt` 和 `dueDate` 算状态。所有仓储读取都返回 `copy()`，外部改不到仓储内部对象。编号用 `IdGenerator` 按已有最大数字后缀加一生成，删除后的编号也不复用。”
4. **借书与还书流程（约 70 秒）**
   “借书时先规范化编号，再依次查读者、查图书、查重复未归还记录、查逾期记录、统计未归还数量与上限、检查库存；全部通过后取当前时间截断到秒，生成 `BorrowRecord`，应还日期是借出日期加借阅天数，图书可借数减一，然后把图书和记录两个文件作为一次提交保存；如果抛异常，恢复两边的内存快照。还书按记录编号找到记录，检查未归还、读者归属、图书状态和时间先后，调用 `markReturned` 算逾期天数和罚款，再归还库存并提交两个文件。”
5. **持久化与失败处理（约 70 秒）**
   “三个文件各有固定表头。CSV 工具类自己实现了 RFC 4180 的解析和转义：字段含逗号、双引号、换行时用双引号包裹，内部双引号写两遍。启动时仓储先做表头和行级校验，`LibraryIntegrityValidator` 再查跨实体不变量。保存时 `CsvFileTransaction` 先写同目录 `.tmp`，把已有目标复制成 `.bak`，再逐个用 `ATOMIC_MOVE` 替换，不支持时回退普通替换；如果第二个文件替换失败，会按相反顺序用备份恢复已替换的文件，并清理临时文件，抛 `DataAccessException`；服务层捕获后恢复内存快照，UI 显示‘操作失败，数据未修改’。”
6. **测试与收尾（约 40 秒）**
   “业务时间统一通过 `Clock` 获取，生产用系统时钟，测试可注入固定或可推进的时钟，所以到期日、逾期和罚款可以脱离真实日期测试。输入层按行读取，不使用 `Scanner.nextInt()`，非法输入提示重试，EOF 正常退出，退出码区分 0、1、2。以上是设计主线，具体哪个方法或边界需要我展开都可以。”

> 5 分钟稿里如果提到测试，请不要说“测试全过”之类的话，除非你刚刚实际跑过；可以改成“项目规范要求覆盖这些场景，实际执行结果以我现场运行或提交的测试报告为准”。

---
## 3. 给 C++ / C# 开发者的 Java 心智模型
### 3.1 映射表（C++ / C# → Java）

| 你熟悉的概念 | C++ / C# 里的样子 | 本项目 Java 写法 | 项目里的真实例子 |
|---|---|---|---|
| 命名空间 | `namespace` / `using` | `package` + `import`；目录与包名一致 | `package com.library.service;`、`import com.library.model.Book;` |
| 编译产物 | `.exe` / `.dll` | `.class` 字节码，打包为 JAR | `target/library-management-system.jar` |
| 构建 | CMake / MSBuild / NuGet | Maven（`pom.xml`） | `mvn clean package` |
| 属性 | C# `obj.Title`、C++ getter | 显式 getter；record 用无 `get` 的访问器 | `book.getTitle()`、`rules.maxActiveLoans()` |
| 只读 / 密封 | `const` / `readonly` / `sealed` | `final`（字段、局部、类、方法） | `private final String bookId;`、`public final class Book` |
| 字符串比较 | C# `==` 已重载为值比较；C++ `std::string ==` | `.equals()` / `.equalsIgnoreCase()`；`==` 比引用 | `"--data-dir".equals(args[0])`、`"0".equals(readerId)` |
| 动态数组 | `std::vector` / `List<T>` | `List<T>` 接口 + `ArrayList<T>` 实现 | `List<Book> result = new ArrayList<>();` |
| 字典 | `unordered_map` / `Dictionary<K,V>` | `Map<K,V>` + `LinkedHashMap` / `HashMap` | `Map<String, Book> books = new LinkedHashMap<>();` |
| 只读视图 | `const&` / `IReadOnlyList` | `List.copyOf(...)` 返回不可变副本 | `return List.copyOf(result);` |
| 可能不存在 | `std::optional` / 可空引用 / `out` | `Optional<T>`（只用于返回值） | `bookRepository.findById(id)` |
| 金额 | C# `decimal`；C++ 自己处理 | `BigDecimal`，用字符串构造 | `new BigDecimal("0.50")` |
| 日期时间 | `std::chrono` / `DateTime` | `java.time`：`LocalDate`、`LocalDateTime`、`Clock` | `LocalDateTime.now(clock).withNano(0)` |
| 异常与资源释放 | `try/catch`、C# `using`、C++ RAII | 异常类继承 `RuntimeException`；`try (Reader r = ...)` 自动关闭 | `LibraryException` 体系、`ConfigLoader` |
| 接口 | C# `interface` / C++ 纯虚类 | `interface` + `implements` | `BookRepository`、`FileCommitCoordinator`、`ConsoleIO` |
| 枚举 | C# enum 是整数常量；C++ `enum class` | Java enum 是类，可有字段、构造器、方法 | `BorrowStatus.BORROWED.getDisplayName()` |
| 数据载体 | `struct` / C# `record` / DTO | Java 17 `record` | `BusinessRules`、`BookSearchCriteria`、`CsvFilePayload` |
| lambda / 委托 | lambda / `delegate` / `std::function` | lambda + `@FunctionalInterface` | `orElseThrow(() -> ...)`、`CsvFileTransaction::moveReplacing` |
| 依赖注入 | DI 容器或构造注入 | 纯构造器注入，`Main` 手工组装 | `new BorrowService(bookRepository, readerRepository, ...)` |
| 测试 | gtest / xUnit | JUnit 5（`junit-jupiter` 5.11.4，`test` 作用域） | `pom.xml`、`src/test/java/com/library/support/` |
### 3.2 最少必要 Java 知识（对照项目）
#### (1) JVM / JDK / JRE / JAR

- **JVM**（Java Virtual Machine）：执行 `.class` 字节码的虚拟机，负责内存管理（垃圾回收）和跨平台。
- **JRE**：JVM + 标准类库，能运行 Java 程序。
- **JDK**：JRE + 开发工具（`javac`、`jar` 等），本项目用 JDK 17；`pom.xml` 里 `<maven.compiler.release>17</maven.compiler.release>` 和编译器插件 `<release>17</release>` 限定语言与 API 版本。
- **JAR**：把 `.class` 和资源打成一个 zip 包；`maven-jar-plugin` 在 `MANIFEST.MF` 写入 `Main-Class: com.library.Main`，所以可 `java -jar target/library-management-system.jar` 直接运行。项目唯一的依赖 JUnit 是 `<scope>test</scope>`，不会打进运行时，所以运行时依赖为零。
#### (2) Maven 生命周期
- `mvn clean compile`：清理 `target/` 并编译 `src/main/java` 到 `target/classes`。
- `mvn clean test`：编译并运行 `src/test/java` 下的 JUnit 测试（由 `maven-surefire-plugin` 3.5.2 执行）。
- `mvn clean package`：执行测试并打包出 `target/library-management-system.jar`。
- 坐标：`com.library:library-management-system:1.0.0`；`<finalName>library-management-system</finalName>` 决定 JAR 名。
- 不要在答辩里说 `target/` 已提交或 `mvn test` 的结果，除非你实际运行过；`target/` 与 `data/` 都在 `.gitignore` 里。
#### (3) package / import / 访问修饰符
- `package com.library.service;` 与目录 `com/library/service` 对应；`import com.library.model.Book;` 相当于 C# 的 `using`，Java 没有通配符导入（规范也禁止）。
- 访问修饰符：`public`、`protected`、包私有（不写修饰符，同包可见）、`private`。C# 的 `internal` 大致对应 Java 的默认包私有。
- 项目里大量使用**包私有类**限定边界：`AdminMenu`、`ReaderMenu`、`InputReader`、`ViewFormatter`、`TableFormatter` 都是 `final class`（不写 `public`，只有 `com.library.ui` 包内可见）；`CsvFileTransaction.FileReplacer` 和 `CsvFileTransaction(FileReplacer)` 也是包私有，方便同包测试注入故障，但不暴露给外部。
- 每个文件只放一个顶级 public 类型（规范要求）；嵌套类型如 `InputReader.EndOfInputException`、`CsvUtils.CsvRow`、`CsvFileTransaction.StagedFile` 可以存在。
#### (4) class / interface / enum / record
- `class`：普通类，字段 + 构造器 + 方法。构造器与类同名、无返回类型；`Book` 的公开构造器用于新增图书，全参私有构造器只供 `restore(...)`（从 CSV 恢复）和 `copy()` 使用，保证恢复时也经过校验。
- `interface`：只有方法签名的契约（Java 8+ 可有 `default` 方法，但本项目接口一个 `default` 都没用）；类用 `implements` 实现。项目接口：`BookRepository`、`ReaderRepository`、`BorrowRecordRepository`、`FileCommitCoordinator`、`ConsoleIO`。
- `enum`：Java 枚举是类，可以有字段和构造器。项目 `BookStatus`（`ACTIVE("在架")`、`DELETED("已删除")`）、`ReaderStatus`（`ACTIVE("正常")`、`DELETED("已删除")`）、`BorrowStatus`（`BORROWED("借阅中")`、`OVERDUE("逾期未还")`、`RETURNED("已归还")`）都带 `displayName` 字段和 `getDisplayName()`。
- `record`：Java 16+ 的不可变数据载体，编译器自动生成全参构造器、访问器（名字是字段名而非 `getXxx`）、`equals`/`hashCode`/`toString`；可在紧凑构造器里校验和规范化。项目例子：
  - `BusinessRules(int maxActiveLoans, int loanPeriodDays, BigDecimal dailyFineRate)`：紧凑构造器校验范围并 `setScale(2, RoundingMode.UNNECESSARY)`。
  - `BookSearchCriteria(String keyword, String category, boolean availableOnly)`：紧凑构造器把 `null` 变空串并 `trim()`。
  - `CsvFilePayload(Path path, String content)`、`CsvUtils.CsvRow(int lineNumber, List<String> fields)`（`fields = List.copyOf(fields)`）。
#### (5) static / final / getter
- `static`：属于类而不是实例。项目里 `Main.main`、`BusinessRules.defaults()`、`IdGenerator.nextId(...)`、`ValidationUtils.*`、`CsvUtils.*`、`LibraryIntegrityValidator.validate(...)` 都是静态方法；`static final` 是类常量，如 `BusinessRules.DEFAULT_MAX_ACTIVE_LOANS = 5`、`BorrowRecord.ZERO_FINE = new BigDecimal("0.00")`。规范禁止静态可变全局状态。
- `final`：字段赋值一次后不可再指向别的对象/值（对对象是引用不可变，不是对象内部不可变）；类不可继承；方法不可重写。项目里 `Book.bookId`、`BorrowRecord.recordId/bookId/readerId/borrowedAt/dueDate`、`Reader.readerId/registeredDate`、服务里的仓储/clock 依赖都是 `private final`。`Book`、`Reader`、`BorrowRecord`、`CsvUtils`、三个 Service 与 CSV 仓储实现等大量类声明为 `final class`（record 本身隐式 final；组合优于继承的体现）。
- getter：Java 没有 C# 自动属性，项目用 `getTitle()`、`getAvailableCopies()`、`getDueDate()` 这样的普通方法；record 用 `criteria.keyword()`、`rules.maxActiveLoans()`。派生字段（`availableCopies`、`overdueDays`、`fine`）没有 public setter，只能由领域方法修改。
#### (6) String 与 equals
- Java `String` 不可变；`==` 比较两个引用是否指向同一对象，`.equals()` 比较内容。项目里所有内容比较都用 `.equals()` 或 `.equalsIgnoreCase()`：`"--data-dir".equals(args[0])`、`"0".equals(readerId)`、`"y".equalsIgnoreCase(...)`、`"-".equals(isbnInput)`、`isbn.equals(other.getIsbn())`。
- 常量放左边是习惯写法，避免左边为 `null` 时抛 `NullPointerException`（例如 `"--data-dir".equals(args[0])`）。
- 忽略大小写时用 `toLowerCase(Locale.ROOT)`（`BookService`、`ReaderService`、`ValidationUtils.normalizeIsbn`、`IdGenerator` 的 `String.format(Locale.ROOT, ...)`），避免依赖系统区域设置。
- 枚举比较用 `==` / `!=`（如 `status == BookStatus.ACTIVE`、`record.statusOn(today) != status`），因为枚举常量是单例。
#### (7) 集合：List / ArrayList / Map / LinkedHashMap / Set / Optional
- `List<T>` 是接口，`ArrayList<T>` 是动态数组实现；项目服务里收集结果用 `new ArrayList<>()`，返回时 `List.copyOf(result)` 变成不可变列表（任何修改尝试会抛异常）。
- `Map<K,V>` 是键值映射：仓储内部用 `new LinkedHashMap<>()` 保存 `Map<String, Book> books` 按 ID 存对象；`findAll()` 每次复制后按 `bookId` 排序返回，所以结果顺序是确定的；`LinkedHashMap` 保留插入顺序，便于调试和稳定遍历。`HashMap` 不保证顺序，`LibraryIntegrityValidator` 里只做临时索引（`bookById`、`isbnOwners`、`activeCountsByBook`），不需要顺序。
- `Set<T>` + `HashSet`：`LibraryIntegrityValidator` 用 `Set<String> activePairs` 检测“同一读者 + 同一图书”的重复未归还记录；`CsvFileTransaction` 用 `Set<Path> targets` 检测同一保存单元中重复目标文件；`ConfigLoader` 用 `TreeSet` 排序未知配置键以便输出稳定。
- `Optional<T>`：仅用于可能缺失的返回值，如 `BookRepository.findById` 返回 `Optional<Book>`，调用方 `.orElseThrow(() -> new BusinessException(...))`；项目不用 `Optional` 做字段或参数。
- 集合里存放的是对象引用；因为 `Book` 等是可变的，仓储在 `put`、`findById`、`findAll`、`snapshot` 里都做 `copy()`，避免外部改动内部状态。
#### (8) BigDecimal（对比 C# decimal / double）
- 金额绝不能用 `double` / `float`（二进制浮点表示不了 0.1、0.50 等精确十进制小数）；Java 用 `java.math.BigDecimal`，C# 开发者可类比 `decimal`。
- 必须用字符串构造：`new BigDecimal("0.50")`，不要用 `new BigDecimal(0.50)`（后者会带入二进制误差）。
- 不能用 `==` 比较值，要用 `compareTo`（或 `signum()` 判正负）；项目：`fine.compareTo(BigDecimal.ZERO) != 0`、`dailyFineRate.signum() < 0`。
- 计算必须指定精度和舍入：`dailyFineRate.multiply(BigDecimal.valueOf(days)).setScale(2, RoundingMode.HALF_UP)`；`BusinessRules` 用 `setScale(2, RoundingMode.UNNECESSARY)` 断言配置最多两位小数；`CsvBorrowRecordRepository.prepareWrite` 写 CSV 时用 `record.getFine().setScale(2).toPlainString()`（避免科学计数法）。
- 默认每日罚款 `DEFAULT_DAILY_FINE_RATE = new BigDecimal("0.50")`；未归还记录 `ZERO_FINE = new BigDecimal("0.00")`。
#### (9) java.time：LocalDate / LocalDateTime / Clock / DateTimeFormatter
- `LocalDate`：只有日期，如 `dueDate`、`registeredDate`；`LocalDateTime`：日期时间，如 `borrowedAt`、`returnedAt`；都不可变，不使用 `java.util.Date` / `Calendar` / `SimpleDateFormat`。
- `Clock`：时间来源抽象。生产环境 `Main.main` 传入 `Clock.systemDefaultZone()`；测试可注入 `Clock.fixed(...)` 或项目已有的 `MutableClock`（`src/test/java/com/library/support/MutableClock.java`，使用 UTC，可按 ISO 本地日期时间 `set` / `plusDays` / `plusHours`）。
- 业务代码取时间必须带 clock：`LocalDateTime.now(clock).withNano(0)`（截断到秒）、`LocalDate.now(clock)`；不允许 `LocalDate.now()` 无参调用。
- 时间差用 `ChronoUnit.DAYS.between(dueDate, returnAt.toLocalDate())`；格式用 `DateTimeFormatter`：`CsvUtils.DATE_FORMATTER = DateTimeFormatter.ISO_LOCAL_DATE`，`DATE_TIME_FORMATTER = DateTimeFormatter.ofPattern("uuuu-MM-dd'T'HH:mm:ss").withResolverStyle(ResolverStyle.STRICT)`；界面显示用 `ViewFormatter` 的 `yyyy-MM-dd HH:mm:ss`。
#### (10) 异常体系与 try-with-resources
- Java 异常分 **checked**（继承 `Exception` 但不是 `RuntimeException`，编译器强制 `throws` 或 `try/catch`）和 **unchecked**（继承 `RuntimeException`，不强制声明）。
- 项目异常全部 unchecked：`LibraryException extends RuntimeException`，下面三个子类 `ValidationException`（字段/输入校验）、`BusinessException`（业务状态冲突）、`DataAccessException`（配置文件/数据文件/一致性错误）。这样服务方法签名不用层层 `throws`，UI 只在子菜单循环里 `catch (LibraryException e)` 统一展示中文提示，`Main.run` 做启动阶段的兜底。
- `try-with-resources`（类比 C# `using`）：`ConfigLoader.load` 里 `try (Reader reader = Files.newBufferedReader(configFile, StandardCharsets.UTF_8)) { properties.load(reader); }` 自动关闭 Reader；不再需要 `finally`。
- 包装底层异常必须保留 cause：如 `throw new DataAccessException("...（" + e.getMessage() + "）", e);`；`CsvFileTransaction` 在回滚也失败时用 `failure.addSuppressed(rollbackError)` 保留附加错误。禁止 `catch (Exception e) {}` 静默吞掉；清理临时/备份文件的 `deleteQuietly` 在 `Files.deleteIfExists` 失败时调用 `path.toFile().deleteOnExit()` 兜底，不改变主流程结果。
#### (11) lambda、函数式接口、switch 表达式
- lambda：`orElseThrow(() -> new BusinessException("..."))`、`result.sort(Comparator.comparing(Book::getBookId))`（方法引用：`CsvBookRepository.findAll` 等按编号排序）。
- `@FunctionalInterface`：只有一个抽象方法的接口，可用 lambda 或方法引用实现。项目 `CsvFileTransaction.FileReplacer`（`void replace(Path source, Path target) throws IOException`）默认实现是方法引用 `CsvFileTransaction::moveReplacing`，测试可以注入会抛错的替换器。
- switch 表达式（Java 14+）：`AdminMenu.searchRecords` 中 `BorrowStatus status = switch (statusChoice) { case 1 -> BorrowStatus.BORROWED; case 2 -> BorrowStatus.OVERDUE; case 3 -> BorrowStatus.RETURNED; default -> null; };`；`ConsoleApp.run` 用 `switch (choice) { case 1 -> ...; case 2 -> ...; case 0 -> { ...; return 0; } }`。
- `instanceof` 模式匹配：`if (exception instanceof DataAccessException)`（`ViewFormatter.printError`）。
#### (12) JUnit 5 与测试夹具
- JUnit 5 常见注解：`@Test` 标记测试方法；`@TempDir` 注入临时目录（测试不碰真实 `data/`）；`@DisplayName` 给测试可读名称；`@BeforeEach` / `@AfterEach` 做每个测试前后的准备/清理。断言用 `org.junit.jupiter.api.Assertions`（如 `assertEquals`、`assertThrows`、`assertTrue`）。
- 测试夹具：`TestFixture`（`src/test/java/com/library/support/TestFixture.java`）基于指定数据目录组装真实的三个 CSV 仓储、`CsvFileTransaction`、三个服务和 `MutableClock`；`reload` 用同一目录重新创建夹具，模拟重启。`TestFixture.create` 默认时钟是 `2026-01-01T09:00:00`，默认规则 `BusinessRules.defaults()`。
- 仓库已包含 18 个测试类（合计 141 个测试，如 `BorrowServiceTest`、`CsvFileTransactionTest`、`ConsoleAppTest`、`EndToEndTest` 等）和测试夹具；2026-12-29 实际执行 `mvn clean test` 的结果为 141 个测试全部通过（0 失败、0 错误、0 跳过），`mvn clean package` 构建成功并生成可执行 JAR。答辩前请亲手再运行一次核对，不要在答辩中虚构测试类名或测试结果。
#### (13) 依赖注入（构造器注入）
- 不在类内部 `new` 仓储、`new` 时钟，而是由构造器传入并用 `Objects.requireNonNull(...)` 做非空检查。例如：
  - `BorrowService(BookRepository, ReaderRepository, BorrowRecordRepository, BusinessRules, Clock, FileCommitCoordinator)`
  - `ReaderService(ReaderRepository, BorrowRecordRepository, FileCommitCoordinator, Clock)`
  - `BookService(BookRepository, BorrowRecordRepository, FileCommitCoordinator)`
  - `ConsoleApp(BookService, ReaderService, BorrowService, ConsoleIO, Clock)`
- `Main.run` 按顺序 `new` 出所有实现并注入；测试可以换 `Clock`、换 `FileCommitCoordinator`、换 `ConsoleIO`（`StreamConsoleIO` 可以用 `StringReader` 和 `PrintWriter` 驱动同一套交互代码），不改业务类。这就是“可测试性”的落点。

---
## 4. 必须能讲清的类与代码（10 个核心点）
> 每个条目按“**它拥有什么 / 依赖什么 / 谁调用它 / 为什么存在**”四句话组织，后面给关键路径和公式。读源码时对着 `src/main/java/com/library/...` 看。
### 4.1 `Main` —— 唯一组装入口与退出码
文件：`src/main/java/com/library/Main.java`

**四点**：① 它拥有启动流程：命令行参数解析、默认路径、配置加载、三个 CSV 仓储创建、跨文件一致性校验、依赖组装和退出码映射。 ② 它依赖 `ConfigLoader`、`BusinessRules`、`CsvBookRepository`、`CsvReaderRepository`、`CsvBorrowRecordRepository`、`LibraryIntegrityValidator`、`CsvFileTransaction`、三个 Service、`ConsoleApp`、`ConsoleIO`、`Clock`。 ③ 它由 JVM 调用 `main(String[])`；包内测试可调用 `static int run(String[] args, Clock clock, ConsoleIO io, Path configFile)`，不终止 JVM。 ④ 它存在的意义是把所有依赖集中在一处组装（构造器注入的“组装根”），并把启动失败转成明确的中文提示和退出码。

关键方法：

- `main(String[] args)`：`System.exit(run(args, Clock.systemDefaultZone(), StreamConsoleIO.standard(), DEFAULT_CONFIG_FILE))`；`DEFAULT_CONFIG_FILE = Paths.get("config", "library.properties")`，`DEFAULT_DATA_DIR = Paths.get("data")`。
- `run(...)` 的顺序：
  1. `parseDataDir(args)`；抛 `IllegalArgumentException` 时打印 `"[参数错误] " + e.getMessage()` + 用法，返回 **2**。
  2. `new ConfigLoader().load(configFile)` 得到不可变 `BusinessRules`。
  3. `new CsvBookRepository(dataDir.resolve("books.csv"))`、`new CsvReaderRepository(dataDir.resolve("readers.csv"))`、`new CsvBorrowRecordRepository(dataDir.resolve("borrow-records.csv"))`（构造器里立即 `load()`）。
  4. `LibraryIntegrityValidator.validate(bookRepository, readerRepository, recordRepository)`。
  5. `FileCommitCoordinator commitCoordinator = new CsvFileTransaction();`，然后 `new BookService(bookRepository, recordRepository, commitCoordinator)`、`new ReaderService(readerRepository, recordRepository, commitCoordinator, clock)`、`new BorrowService(bookRepository, readerRepository, recordRepository, rules, clock, commitCoordinator)`。
  6. `new ConsoleApp(bookService, readerService, borrowService, io, clock).run()`，返回它的返回值（正常为 0）。
  7. 捕获 `LibraryException` → 打印 `"[启动失败] " + e.getMessage()`，返回 **1**；捕获其余 `RuntimeException` → 打印 `"[系统错误] 系统发生未预期错误，程序终止。"`，返回 **1**（不打印堆栈）。
- `parseDataDir(String[] args)`：无参数 → `data`；`args.length == 2 && "--data-dir".equals(args[0])` → 取 `args[1].trim()`，空则 `"--data-dir 后必须提供非空目录路径"`；`Paths.get(raw)` 异常则 `"数据目录路径不合法：" + raw`；路径存在但不是目录则 `"数据目录路径是文件而不是目录：" + raw`；其他参数形式 → `"不支持的命令行参数：" + Arrays.toString(args)`。
- 用法文本：`用法：java -jar target/library-management-system.jar [--data-dir <数据目录>]` 和 `不指定 --data-dir 时默认使用当前工作目录下的 data/ 目录。`

补充：`BusinessRules`（`config/BusinessRules.java`）是 record，默认值 `5` / `30` / `new BigDecimal("0.50")`，紧凑构造器校验：`borrow.max-active` 1–100、`loan.period-days` 1–365、`fine.daily-rate` 非空、非负、scale ≤ 2，最后 `setScale(2, RoundingMode.UNNECESSARY)`。`ConfigLoader`（`config/ConfigLoader.java`）在文件不存在时返回 `BusinessRules.defaults()`；存在时用 UTF-8 读取，未知键以 `TreeSet` 排序后抛 `DataAccessException("配置文件 ... 包含未知配置项：...")`；整数/小数解析失败或 `BusinessRules` 校验失败统一包成 `DataAccessException`。
### 4.2 `BorrowService.borrowBook(String readerId, String bookId)` —— 借书六步校验
文件：`src/main/java/com/library/service/BorrowService.java`

**四点**：① 它拥有借书这个跨实体流程：读者/图书有效性、重复借阅、逾期停借、借阅上限、库存检查、记录创建、库存扣减和两个文件的提交。 ② 它依赖 `BookRepository`、`ReaderRepository`、`BorrowRecordRepository`、`BusinessRules`、`Clock`、`FileCommitCoordinator`。 ③ 它被管理员 `AdminMenu.borrowBook()` 和读者 `ReaderMenu.borrowBook()`（传当前读者编号）调用。 ④ 它存在是因为借书同时违反多条业务规则并同时修改图书与记录两个文件，必须在一个服务方法里按固定顺序校验并保证原子保存/回滚。

实际校验顺序（只报第一个不满足的规则，编号先 `normalizeId`：`null` 变空串再 `trim()`）：

1. 读者编号为空 → `BusinessException("借阅失败：读者编号不能为空")`；读者不存在 → `"借阅失败：读者不存在：" + readerId`；`!reader.isActive()` → `"借阅失败：读者已删除，不能借阅：" + readerId`。
2. 图书编号为空 → `"借阅失败：图书编号不能为空"`；图书不存在 → `"借阅失败：图书不存在：" + bookId`；`!book.isActive()` → `"借阅失败：图书已删除，不能借阅：" + bookId`。
3. 重复未归还：遍历 `recordRepository.findAll()`，若 `!record.isReturned() && record.getReaderId().equals(normalizedReaderId) && record.getBookId().equals(normalizedBookId)` → `"借阅失败：读者 " + readerId + " 已借阅《" + book.getTitle() + "》（" + bookId + "）且尚未归还"`。
4. 逾期停借 + 统计未归还数：同一遍循环里跳过已归还或别的读者的记录；该读者未归还记录中只要有 `record.isOverdue(today)`（即 `today.isAfter(dueDate)`）就立刻抛 `"借阅失败：读者 ... 存在逾期未还记录（" + recordId + "，图书 " + bookId + "），请先归还后再借阅"`；否则 `activeCount++`。
5. 上限：`activeCount >= rules.maxActiveLoans()` → `"借阅失败：读者 ... 当前未归还 " + activeCount + " 本，已达到借阅上限 " + rules.maxActiveLoans() + " 本"`。
6. 库存：`book.getAvailableCopies() <= 0` → `"借阅失败：图书《" + title + "》（" + bookId + "）当前无可借库存"`。

全部通过后：

```text
now        = LocalDateTime.now(clock).withNano(0)       // 截断到秒
today      = now.toLocalDate()
dueDate    = today.plusDays(rules.loanPeriodDays())    // 默认 30 天后
recordId   = recordRepository.nextId()                 // BR + 6 位
record     = new BorrowRecord(recordId, normalizedBookId, normalizedReaderId, now, dueDate)
             // returnedAt=null, overdueDays=0, fine=0.00
updatedBook = book.copy(); updatedBook.borrowCopy()    // availableCopies - 1
bookRepository.put(updatedBook);
recordRepository.put(record);
commitCoordinator.commit(List.of(bookRepository.prepareWrite(), recordRepository.prepareWrite()));
return record.copy();
```

- 操作前先 `booksBefore = bookRepository.snapshot()`、`recordsBefore = recordRepository.snapshot()`；`try` 块里任何 `RuntimeException`（包括 `nextId` 超上限、`commit` 抛 `DataAccessException`）都会 `restore` 两个快照后重新抛出。
- 注意：`activeCount` 只统计非逾期记录，但因为遇到第一条逾期就抛异常，所以不影响“先报逾期、再报上限”的顺序。
- `nextId` 在 `try` 内调用，即使编号达到 999999 抛 `BusinessException`，也会走 `restore`（此时尚未改动，等价于无操作）。
### 4.3 `BorrowService` 还书三兄弟：`returnBook` / `returnBookForReader` / `returnBookInternal`
文件：`src/main/java/com/library/service/BorrowService.java`

**四点**：① 它们拥有还书流程：记录定位、已归还检查、读者归属检查、图书状态检查、时间倒流检查、逾期/罚款计算、库存归还和双文件提交。 ② 它们依赖三个仓储、`BusinessRules`、`Clock`、`FileCommitCoordinator`（外部方法只多了 `actingReaderId` 参数）。 ③ `returnBook(recordId)` 被管理员 `AdminMenu.returnBook()` 调用（`requiredReaderId = null`，不限制归属）；`returnBookForReader(actingReaderId, recordId)` 被 `ReaderMenu.returnBook()` 调用；两者都进入私有 `returnBookInternal(recordId, requiredReaderId)`。 ④ 它们存在是因为管理员代还和读者自还共享同一套规则，但读者端必须强制“只能还自己的记录”，把这个差异收在 `requiredReaderId` 上避免重复代码。

`returnBookForReader` 先 `normalizeId(actingReaderId)`，为空抛 `"归还失败：读者编号不能为空"`，再调用 `returnBookInternal(recordId, actor)`。

`returnBookInternal` 实际顺序与提示：

1. 记录编号为空 → `"归还失败：借阅记录编号不能为空"`。
2. 记录不存在 → `"归还失败：借阅记录不存在：" + recordId`。
3. `existing.isReturned()` → `"归还失败：借阅记录 " + recordId + " 已经归还，不能重复归还"`。
4. 读者端归属：`requiredReaderId != null && !existing.getReaderId().equals(requiredReaderId)` → `"归还失败：不能归还其他读者的借阅记录 " + recordId`。
5. 图书不存在 → `"归还失败：借阅记录关联的图书不存在：" + bookId`；`!book.isActive()` → `"归还失败：借阅记录关联的图书已删除，数据异常：" + bookId`（正常数据不会出现，属于防御校验）。
6. `returnAt = LocalDateTime.now(clock).withNano(0)`；若 `returnAt.isBefore(existing.getBorrowedAt())` → `"归还失败：当前时间早于借出时间，无法归还记录 " + recordId`。

计算与保存：

```text
updatedRecord = existing.copy();
updatedRecord.markReturned(returnAt, rules.dailyFineRate());
  // overdueDays = max(0, DAYS.between(dueDate, returnAt.toLocalDate()))
  // fine        = dailyFineRate × overdueDays, setScale(2, HALF_UP)
updatedBook = book.copy(); updatedBook.returnCopy();   // availableCopies + 1
bookRepository.put(updatedBook); recordRepository.put(updatedRecord);
commitCoordinator.commit(List.of(bookRepository.prepareWrite(), recordRepository.prepareWrite()));
return updatedRecord.copy();
```

失败同样 `restore` 两个快照。注意：`returnBookInternal` 不单独检查读者状态——进入读者端时 `ConsoleApp` 已用 `getActiveReader` 校验过，且有效数据中未归还记录的读者必然是 `ACTIVE`（`deleteReader` 与 `LibraryIntegrityValidator` 都保证这一点）；管理员还书只是省略了读者归属校验。
### 4.4 `BookService` —— 图书新增、修改、删除与查询规则
文件：`src/main/java/com/library/service/BookService.java`

**四点**：① 它拥有图书管理规则：ID 生成、ISBN 规范化与全库唯一（含已删除）、馆藏总数与未归还数约束、逻辑删除、组合查询、写后持久化与内存回滚。 ② 它依赖 `BookRepository`、`BorrowRecordRepository`（只用来统计未归还数）、`FileCommitCoordinator`。 ③ 它被 `AdminMenu` 的图书管理子菜单和 `ReaderMenu.searchBooks()`（只读查询）调用；`ViewFormatter.formatRecords` 通过 `findBookIncludingDeleted` 解析历史书名。 ④ 它存在是因为图书的“能不能改/能不能删/可借数怎么变”必须统一在服务层判断，UI 和仓储都不该决定这些规则。

关键方法与顺序：

- `addBook(isbn, title, author, category, totalCopies)`：
  1. `snapshot()`；
  2. `bookId = bookRepository.nextId()` → `new Book(bookId, isbn, title, author, category, totalCopies)`：构造器内 `ValidationUtils.requireId(bookId, "B", "图书编号")`、`normalizeIsbn(isbn)`、`requireText(title, "书名", 100)`、`requireText(author, "作者", 50)`、`requireText(category, "分类", 30)`、`requireIntInRange(totalCopies, "馆藏总册数", 1, 9999)`；初始 `availableCopies = totalCopies`、`status = ACTIVE`；
  3. `ensureUniqueIsbn(book.getIsbn(), null)`：`isbn == null` 直接返回（多本书都可以不填 ISBN）；否则遍历 `bookRepository.findAll()`（含已删除），发现相同 ISBN 抛 `BusinessException("ISBN 已存在：" + isbn + "（已由图书 " + other.getBookId() + " 使用，已删除图书同样占用 ISBN）")`；
  4. `put` → `commitCoordinator.commit(List.of(bookRepository.prepareWrite()))` → 返回 `book.copy()`；异常 `restore`。
- `updateBook(bookId, isbn, title, author, category, totalCopies)`：
  1. `snapshot()` → `requireActiveBook(bookId)`（空：`"图书编号不能为空"`；不存在：`"图书不存在：" + id`；已删除：`"图书已删除，无法操作：" + id`）；
  2. `activeLoanCount(bookId)`：遍历所有记录统计 `!record.isReturned() && record.getBookId().equals(bookId)`；
  3. `totalCopies < 1 || totalCopies > 9999` → `ValidationException("馆藏总册数必须在 1 到 9999 之间")`；
  4. `totalCopies < activeLoans` → `BusinessException("修改失败：图书 " + bookId + " 当前有 " + activeLoans + " 本未归还，馆藏总册数不能少于 " + activeLoans)`；
  5. `updated = existing.copy(); updated.updateInfo(isbn, title, author, category, totalCopies, activeLoans)`：`ensureActive()`；`activeLoanCount < 0` 抛 `IllegalArgumentException`；规范化并校验 isbn/title/author/category；再次校验总数范围；`newTotalCopies < activeLoanCount` 抛 `IllegalArgumentException("馆藏总册数不能低于当前未归还数量")`；最后 `availableCopies = newTotalCopies - activeLoanCount`；
  6. `ensureUniqueIsbn(updated.getIsbn(), updated.getBookId())`（排除自身）；
  7. `put` → 提交单文件 → 返回副本；异常 `restore`。
- `deleteBook(bookId)`：`snapshot()` → `requireActiveBook` → `activeLoanCount` → 若 `> 0` 抛 `BusinessException("删除失败：图书 " + bookId + "《" + title + "》仍有 " + activeLoans + " 本未归还，不能删除")`；否则 `deleted = existing.copy(); deleted.markDeleted(0)`：`markDeleted` 内部要求 `activeLoanCount == 0`，然后 `status = DELETED; availableCopies = 0`（保留 `totalCopies` 与 `isbn`）；`put` → 提交 → 异常 `restore`。
- 查询：`listActiveBooks()` 调用 `searchBooks(BookSearchCriteria.empty())`；`searchBooks(criteria)` 先 `Objects.requireNonNull(criteria, "查询条件不能为空")`，关键词和分类 `toLowerCase(Locale.ROOT)`；只保留 `book.isActive()`；关键词非空时在 `title`、`author`、`category`、非空 `isbn` 中做 `contains`；分类非空时与 `book.getCategory().toLowerCase(Locale.ROOT)` 精确相等；`availableOnly()` 为真时要求 `availableCopies > 0`；结果按 `findAll()` 的 `bookId` 升序，最后 `List.copyOf(result)`。`getActiveBook` 返回在架图书副本；`findBookIncludingDeleted` 返回 `Optional<Book>`，供历史记录显示书名。
- 模型防御与业务校验的分工：`Book.updateInfo`、`borrowCopy`、`returnCopy`、`markDeleted` 里的检查用 `IllegalArgumentException`（编程错误/不变量破坏）；面向用户的失败（不存在、已删除、ISBN 重复、总数低于未归还数）在 `BookService` 里用 `BusinessException` / `ValidationException` 提前抛出。
### 4.5 `ReaderService` —— 读者注册、修改、删除与查询
文件：`src/main/java/com/library/service/ReaderService.java`

**四点**：① 它拥有读者管理规则：注册字段规范化、注册日期取业务时钟、仅正常读者可改可删、存在未归还借阅时禁止删除、关键词查询、持久化与回滚。 ② 它依赖 `ReaderRepository`、`BorrowRecordRepository`、`FileCommitCoordinator`、`Clock`。 ③ 它被 `AdminMenu` 的读者管理子菜单、`ConsoleApp.enterReaderMenu()`（`getActiveReader`）和 `ViewFormatter.formatRecords`（`findReaderIncludingDeleted`）调用。 ④ 它存在是因为读者资料的清理规则、删除约束和注册日期都应由服务层与模型共同保证，UI 只收集输入。

关键方法：

- `registerReader(name, phone, email)`：`snapshot()` → `readerId = readerRepository.nextId()` → `new Reader(readerId, name, phone, email, LocalDate.now(clock))` → `put` → 提交 `readers.csv` → 返回副本；异常 `restore`。`Reader` 构造器：`requireId(readerId, "R", "读者编号")`、`requireText(name, "姓名", 50)`、`normalizePhone(phone)`、`normalizeEmail(email)`、`registeredDate` 非空、初始 `status = ACTIVE`。
  - 电话：长度 5–20，正则 `^[0-9+\- ]+$`，且至少包含 5 位数字；不要求唯一。
  - 邮箱：空或全空白 → `null`；非空 trim 后长度 ≤ 100 且匹配 `^[^@\s]+@[^@\s]+\.[^@\s]+$`。
- `updateReader(readerId, name, phone, email)`：`snapshot()` → `requireActiveReader`（空/不存在/已删除提示同图书模式：`"读者编号不能为空"`、`"读者不存在：" + id`、`"读者已删除，无法操作：" + id`）→ `copy()` → `updateContact(name, phone, email)`（`ensureActive` 后重新规范化校验并赋值）→ `put` → 提交 → 返回副本；异常 `restore`。`email` 传 `null` 或空串就会清空（规范化为 `null`），UI 用回车表示保持不变、输入 `-` 表示传 `null`。
- `deleteReader(readerId)`：`snapshot()` → `requireActiveReader` → `activeLoanCount(readerId)` → 若 `> 0` 抛 `BusinessException("删除失败：读者 " + readerId + "（" + name + "）仍有 " + activeLoans + " 本未归还，不能删除")` → `copy().markDeleted(0)`（`status = DELETED`）→ `put` → 提交；异常 `restore`。
- `searchReaders(criteria)`：`Objects.requireNonNull(criteria, "查询条件不能为空")`；`keyword` 转小写；只保留 `reader.isActive()`；`keyword` 为空，或 `readerId`、`name`、`phone` 任一小写后 `contains(keyword)`；结果按 `readerId` 升序并 `List.copyOf`。`listActiveReaders()` 等价于空关键词查询。
### 4.6 `LibraryIntegrityValidator.validate(...)` —— 启动时的跨文件一致性防线
文件：`src/main/java/com/library/service/LibraryIntegrityValidator.java`

**四点**：① 它拥有三个 CSV 加载之后的跨实体不变量校验：ISBN 全库唯一、记录引用存在、未归还记录不引用已删除对象、同一读者同一图书最多一条未归还、库存等式、已删除图书可借数为 0。 ② 它依赖三个仓储接口（只读 `findAll()`），不依赖服务、UI 或文件细节。 ③ 它由 `Main.run` 在三个仓储构造完成之后、服务创建之前调用一次；任何失败抛 `DataAccessException`，最终由 `Main` 打印 `[启动失败]` 并以 1 退出。 ④ 它存在是因为单个仓储只能校验自己那一行的字段，跨文件的关系（库存对不对、是否引用了不存在的 ID、是否有重复未归还）必须等三张表都加载完才能检查，防止“半加载/脏数据”进入业务层。

实际步骤（按代码顺序）：

1. 用 `HashMap<String, Book> bookById` 和 `HashMap<String, String> isbnOwners` 遍历图书；非空 ISBN 用 `putIfAbsent`，发现已存在则抛 `DataAccessException("数据一致性校验失败：图书 " + existingOwner + " 与 " + bookId + " 使用了相同的 ISBN " + isbn)`（已删除图书也参与）。
2. 建 `readerById`。
3. 遍历所有借阅记录：
   - 图书不存在 → `"数据一致性校验失败：借阅记录 " + recordId + " 引用了不存在的图书 " + bookId`；
   - 读者不存在 → `"…引用了不存在的读者 " + readerId`；
   - 未归还记录：若图书记录为 `!book.isActive()` → `"未归还记录 " + recordId + " 引用了已删除的图书 " + bookId`；若读者 `!reader.isActive()` → `"未归还记录 " + recordId + " 引用了已删除的读者 " + readerId`；`Set<String> activePairs` 用 `readerId + "|" + bookId` 去重，重复则 `"读者 " + readerId + " 对图书 " + bookId + " 存在多条未归还记录"`；`activeCountsByBook.merge(bookId, 1, Integer::sum)`。
4. 每本书按状态校验库存：若 `book.isActive()`，计算 `expectedAvailable = book.getTotalCopies() - activeCount`，若 `book.getAvailableCopies() != expectedAvailable` → `"图书 " + bookId + " 的库存不一致，总册数 " + total + "，未归还 " + activeCount + "，可借册数应为 " + expectedAvailable + "，实际为 " + available`；否则（`DELETED` 图书）只要求 `availableCopies == 0`，不为 0 则 → `"已删除图书 " + bookId + " 的可借册数必须为 0，实际为 " + available`（已删除图书的未归还记录在前一步已被禁止，`activeCount` 必为 0；`totalCopies` 保留用于历史追溯）。因此删除图书后重启可以正常通过校验（`docs/demo-data` 的 B000005 就是已删除图书）。

行级不变量由各个模型构造器在加载时先校验：`Book` 校验 ID、字段、`0 ≤ availableCopies ≤ totalCopies`、状态非空；`Reader` 校验 ID、字段、状态、注册日期；`BorrowRecord` 校验 ID、时间顺序、未归还记录 `overdueDays == 0` 且 `fine == 0.00`、已归还记录 `returnedAt ≥ borrowedAt` 且 `overdueDays` 与应还/归还日期一致。注意：校验器**不**要求历史记录的 `fine` 等于“当前配置费率 × overdueDays”，因为配置可能已变，历史罚款在归还时固化。
### 4.7 `CsvFileTransaction` —— 临时文件、备份、原子替换与回滚
文件：`src/main/java/com/library/repository/CsvFileTransaction.java`（接口：`FileCommitCoordinator.java`，数据载体：`CsvFilePayload.java`）

**四点**：① 它拥有多文件保存的提交协议：同目录写 `.tmp`、复制已有目标为 `.bak`、逐个替换，任何一步失败回滚已替换文件并清理临时/备份。 ② 它依赖 `java.nio.file`（`Files`、`Path`、`StandardCopyOption`）和包私有的函数式接口 `FileReplacer`（`void replace(Path source, Path target) throws IOException`），不依赖任何 service/model。 ③ 它被三个 Service 通过 `FileCommitCoordinator` 接口调用：`commit(List<CsvFilePayload>)`；生产默认构造器 `new CsvFileTransaction()` 使用 `CsvFileTransaction::moveReplacing`，测试可用包私有构造器注入会抛 `IOException` 的替换器。 ④ 它存在是因为“直接覆盖写”在写到一半失败时会损坏原文件，而且借书/还书要同时改两个文件，必须有一个统一的“要么都成功、要么都恢复”的提交机制。

`commit` 三阶段（实际代码）：

1. **参数与临时文件**：`payloads == null` → `DataAccessException("保存失败：文件清单不能为空")`；空列表直接返回。对每个 payload：`target = payload.path().toAbsolutePath().normalize()`；`Set<Path> targets` 检查重复（`IOException("同一保存单元中出现重复目标文件：" + target)`）；`Files.isDirectory(target)` 报错；父目录为空报错；`Files.createDirectories(parent)`（首次保存自动创建 `data/` 等目录）；`temp = target.resolveSibling(target.getFileName() + ".tmp")`；先创建 `StagedFile(target, temp, backup)` 并加入 `stagedFiles`（保证写入中途失败也能清理半成品 `.tmp`），再执行 `Files.writeString(temp, payload.content(), UTF_8, CREATE, TRUNCATE_EXISTING, WRITE)`。任何 `IOException` → `cleanupTemps(stagedFiles)` → `DataAccessException("保存数据失败，数据未修改：" + e.getMessage(), e)`。
2. **备份**：对每个 staged 文件，若 `Files.exists(target)` 则 `Files.copy(target, backup, REPLACE_EXISTING)` 并标记 `hadOriginal = true`；失败 → `cleanupTemps` + `cleanupBackups` → `"保存数据失败，数据未修改：..."`。
3. **替换**：按顺序 `replacer.replace(file.temp, file.target)` 并记录到 `replaced`；默认实现 `moveReplacing`：
   ```java
   try {
       Files.move(source, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
   } catch (AtomicMoveNotSupportedException e) {
       Files.move(source, target, StandardCopyOption.REPLACE_EXISTING);
   }
   ```
   若替换阶段抛 `IOException | RuntimeException`：`rollback(replaced)` 逆序遍历已替换文件——`hadOriginal` 为真则 `Files.copy(backup, target, REPLACE_EXISTING)` 恢复，否则 `Files.deleteIfExists(target)`（原本不存在的新文件要删掉）。随后 `cleanupTemps`；若回滚成功，再 `cleanupBackups` 并抛 `DataAccessException("保存数据失败，已回滚到操作前状态：" + e.getMessage(), e)`；若回滚自身也失败，则保留 `.bak` 供人工恢复，把回滚的 `IOException` 作为 suppressed 挂在最终异常上，消息为“保存数据失败，且回滚未完全成功，请检查同目录 .bak 备份文件：...”。
4. **成功**：`cleanupBackups(stagedFiles)` 删除备份；`.tmp` 已被 move 走。清理失败由 `deleteQuietly` 调用 `path.toFile().deleteOnExit()` 兜底，不影响主流程结果。

边界说明：整个提交是**单进程内**语义，不提供跨进程并发控制；`ATOMIC_MOVE` 只保证单个文件替换的原子性，多个文件之间没有日志/两阶段提交协议，如果进程在替换两个文件之间崩溃，磁盘上可能出现一新一旧，重启时一致性校验会拒绝加载（这是可以说明的已知限制）。临时/备份文件与目标同目录（`books.csv.tmp`、`books.csv.bak`），不要把它们当数据文件。
### 4.8 `CsvBookRepository` 与 `CsvUtils` —— CSV 加载、校验与序列化
文件：`src/main/java/com/library/repository/CsvBookRepository.java`、`CsvUtils.java`（另两个仓储 `CsvReaderRepository.java`、`CsvBorrowRecordRepository.java` 同一模式）

**四点**：① `CsvBookRepository` 拥有图书内存集合与 `books.csv` 之间的映射：加载校验、按 ID 查找、排序查询、编号生成委托、快照/恢复、生成待写入内容。 ② 它依赖 `CsvUtils`（解析/渲染）、`Book` / `BookStatus`（模型校验）、`IdGenerator`；`CsvUtils` 只依赖 JDK。 ③ 它被 `Main` 创建，被 `BookService` 和 `LibraryIntegrityValidator` 通过 `BookRepository` 接口调用。 ④ 它存在是为了把“文件格式细节”（表头、列数、引号转义、行号报错）与业务规则隔离；仓储不判断“能不能借/能不能删”，只负责把行加载成对象并把对象写回规范 CSV。

`CsvBookRepository` 关键点：

- `HEADERS = List.of("book_id","isbn","title","author","category","total_copies","available_copies","status")`；内部 `Map<String, Book> books = new LinkedHashMap<>()`；构造器检查路径非空，`filePath.toAbsolutePath().normalize()` 后立即 `load()`。
- `load()` 调用 `CsvUtils.readTable(filePath, HEADERS)`，逐行：
  - 列数不等于 8 → `IllegalArgumentException("列数错误：期望 8 列，实际 N 列")`；
  - `bookId = fields.get(0)`，重复 → `"存在重复图书编号：" + bookId`；
  - `Book.restore(bookId, emptyToNull(fields.get(1)), fields.get(2), fields.get(3), fields.get(4), Integer.parseInt(fields.get(5).trim()), Integer.parseInt(fields.get(6).trim()), BookStatus.valueOf(fields.get(7).trim()))`；
  - 任何 `RuntimeException` 都被 catch 并包成 `DataAccessException("数据文件 " + filePath + " 第 " + row.lineNumber() + " 行解析失败：" + e.getMessage(), e)`（行号是该记录起始物理行，从 1 开始）。
- `findAll()` 每次复制所有对象并按 `bookId` 排序；`findById` 返回 `Optional.of(copy)`；`nextId()` 调用 `IdGenerator.nextId("B", books.keySet(), "图书")`；`put(book)` 存 copy；`snapshot()` 就是 `findAll()`；`restore(snapshot)` 先 `books.clear()` 再逐个 `put` copy。
- `prepareWrite()`：按 `findAll()` 排序生成每行字段，`isbn == null` 写 `""`，状态用 `book.getStatus().name()`，最后 `new CsvFilePayload(filePath, CsvUtils.render(HEADERS, rows))`。

`CsvUtils` 关键点：

- 常量：`DATE_FORMATTER = DateTimeFormatter.ISO_LOCAL_DATE`（`yyyy-MM-dd`）；`DATE_TIME_FORMATTER = DateTimeFormatter.ofPattern("uuuu-MM-dd'T'HH:mm:ss").withResolverStyle(ResolverStyle.STRICT)`（严格、不接受小数秒）。
- `readTable(file, expectedHeader)`：路径 `null` 报错；`!Files.exists(file)` → `List.of()`；是目录报错；`Files.readString(file, UTF_8)`（IOException 包成 `DataAccessException("读取数据文件失败：...")`）；内容为空 → `List.of()`；`parse(content, file)`；解析结果为空 → `List.of()`；首行 `fields` 必须 `equals(expectedHeader)`，否则 `DataAccessException("数据文件表头不匹配：" + file + " 第 1 行，期望 ...，实际 ...")`；返回去掉表头后的不可变列表。所以“文件不存在 / 0 字节 / 只有表头”都是合法空数据。
- `parse` 是手写状态机：`inQuotes` 内遇到 `""` 追加一个 `"`；引号内允许逗号、`\r\n`/`\r`/`\n`（统一追加 `\n` 并增加行号）；闭合引号后只允许逗号或换行，否则 `CSV 格式错误：file 第 N 行：双引号闭合后只能出现逗号或换行`；未加引号字段中出现 `"` → `未加引号的字段中间不能出现双引号`；空行 → `CSV 中不允许空行`；文件末尾仍在引号内 → `双引号未闭合`。每条记录记录起始物理行号 `lineNumber`。
- `escape(value)`：`null` → `""`；包含 `,`、`"`、`\r`、`\n` 时用 `"` 包裹并把内部 `"` 替换为 `""`；否则原样返回。
- `render(header, rows)`：表头不能为空；每行列数必须等于表头列数否则 `IllegalArgumentException("数据行列数必须与表头一致")`；每个字段经 `escape`；每行末尾追加 `\n`（包括最后一行）。
- 其它两个仓储的差异：`CsvReaderRepository` 表头 `reader_id,name,phone,email,status,registered_date`，日期 `LocalDate.parse(..., DATE_FORMATTER)`，状态 `ReaderStatus.valueOf(...)`；`CsvBorrowRecordRepository` 表头 `record_id,book_id,reader_id,borrowed_at,due_date,returned_at,overdue_days,fine`，`returned_at` 空串 → `null`，`fine` 用 `new BigDecimal(...trim())`（字符串解析避免浮点误差），`overdueDays` 用 `Integer.parseInt`，然后 `BorrowRecord.restore(...)` 做行内一致性校验；`prepareWrite` 中罚款写 `record.getFine().setScale(2).toPlainString()`。
### 4.9 UI 边界：`ConsoleApp` / `AdminMenu` / `ReaderMenu` / `InputReader` / `ConsoleIO`
文件：`src/main/java/com/library/ui/ConsoleApp.java`、`AdminMenu.java`、`ReaderMenu.java`、`InputReader.java`、`ConsoleIO.java`、`StreamConsoleIO.java`、`ViewFormatter.java`、`TableFormatter.java`

**四点**：① 它们拥有菜单展示、逐行输入解析与重试、确认/取消、表格输出和异常到中文提示的转换；不直接修改实体或访问仓储。 ② 它们依赖三个 Service、`ConsoleIO`（输入输出抽象）、`InputReader`（行解析封装）、`Clock`（显示派生状态用当天日期）。 ③ `Main` 创建 `ConsoleApp` 并调用 `run()`；`ConsoleApp` 创建 `AdminMenu` 或以 `Reader` 创建 `ReaderMenu`；所有业务调用都走 Service 方法。 ④ 它们存在是为了把交互与业务分开：业务规则可脱离控制台测试（`StreamConsoleIO` 可注入 `StringReader`/`PrintWriter` 脚本化输入输出），同时保证非法输入不会让进程崩溃。

关键点：

- `ConsoleApp.run()`：循环打印主菜单（`1. 管理员端`、`2. 读者端`、`0. 退出`），`input.readInt("请选择: ", 0, 2)`；`1` → `new AdminMenu(...).run()`；`2` → `enterReaderMenu()`；`0` → 打印 `感谢使用，再见。` 并返回 0；捕获 `InputReader.EndOfInputException` → 打印空行和 `输入已结束，系统退出。` 并返回 0。
- `enterReaderMenu()`：`input.readNonBlank("请输入读者编号（输入 0 返回主菜单）: ")`；输入 `"0"` 直接返回主菜单；否则 `readerService.getActiveReader(readerId)`，不存在/已删除会抛 `BusinessException` 被这里 catch 并用 `ViewFormatter.printError` 显示；成功打印 `欢迎，name（readerId）！` 然后 `new ReaderMenu(reader, ...).run()`。
- `AdminMenu.run()`：菜单 `1. 图书管理`、`2. 读者管理`、`3. 借阅管理`、`0. 返回主菜单`，`readInt("请选择: ", 0, 3)`。三个子菜单各自循环，每个子菜单都在 `try { switch ... } catch (LibraryException e) { ViewFormatter.printError(io, e); }` 里执行操作，所以业务错误只提示、不退出子菜单。子菜单编号和具体提示见第 6 节演示脚本。
- `updateBook()` / `updateReader()` 的可选字段语义：回车 = `input.readOptional` 得到空串 → 保留 `current` 值；输入 `-` → 传 `null`（清空 ISBN 或 email）；其他值作为新值。总册数用 `readOptionalInt(..., 1, 9999)`，回车返回 `null` 保留当前值。
- `deleteBook()` / `deleteReader()`：先 `getActiveBook`/`getActiveReader`（不存在/已删除直接报错），再 `input.confirm("确认删除...？(y/N): ")`；`confirm` 只在 `"y".equalsIgnoreCase(readLine(prompt))` 时返回 `true`，其他（包括直接回车）返回 `false` 并打印 `已取消。`；确认后才调用 Service。
- `ReaderMenu.run()`：菜单 `1. 查询/浏览图书`、`2. 借书`、`3. 还书`、`4. 我的当前借阅`、`5. 我的历史记录`、`0. 返回主菜单`，`readInt("请选择: ", 0, 5)`。`borrowBook()` 调 `borrowService.borrowBook(reader.getReaderId(), bookId)`；`returnBook()` 先 `listCurrentLoans(readerId)`，为空提示 `你当前没有未归还的图书，无需还书。`，否则打印当前借阅表并读记录编号，输入 `0` 取消，否则 `returnBookForReader(reader.getReaderId(), recordId)`；`showCurrentLoans` / `showHistory` 分别调用 `listCurrentLoans` / `listReaderHistory`。
- `InputReader`（包私有）：
  - `readLine`：`io.readLine(prompt)` 返回 `null`（EOF）→ 抛 `EndOfInputException`；否则 `trim()` 返回。
  - `readNonBlank`：空串时打印 `输入不能为空，请重新输入。` 并循环重读。
  - `readInt(prompt, min, max)`：非法或越界时打印 `输入无效，请输入 min 到 max 之间的整数。` 并重读。
  - `readOptionalInt`：空串返回 `null`；非法时打印 `输入无效，请输入 min 到 max 之间的整数，或直接回车保持不变。` 并重读。
  - `confirm`：仅 `y` / `Y` 为真。
  - 全部按行解析，不用 `Scanner.nextInt()`，避免遗留换行的经典问题。
- `ConsoleIO` / `StreamConsoleIO`：`readLine(prompt)` 先打印 prompt 再 `BufferedReader.readLine()`，`IOException` 返回 `null`（当 EOF 处理）；`print`/`println` 后 `flush`；`standard()` 绑定 `System.in` / `System.out`。UI 之外没有任何 `System.out`/`System.err` 打印（`ConsoleIO` 的 javadoc 除外）。
- `ViewFormatter.printError(io, exception)`：`exception instanceof DataAccessException` → `[错误] 操作失败，数据未修改：` + message；其他 `LibraryException` → `[错误] ` + message。`formatRecords(records, bookService, readerService, today)` 用 `findBookIncludingDeleted` / `findReaderIncludingDeleted` 显示书名/读者名（找不到显示 `(未知图书)` / `(未知读者)`），状态用 `record.statusOn(today).getDisplayName()`，逾期天数用 `record.overdueDaysOn(today)`，罚款列已归还显示 `fine.toPlainString()`、未归还显示 `-`。`TableFormatter` 按显示宽度对齐中文（全角按 2 列）。
### 4.10 `BorrowRecord` —— 派生状态、边界与归还固化
文件：`src/main/java/com/library/model/BorrowRecord.java`（状态枚举：`BorrowStatus.java`）

**四点**：① 它拥有借阅记录字段、记录内部不变量、派生状态、实时逾期天数、归还时固化 `overdueDays` / `fine` 的行为，以及深拷贝。 ② 它依赖 `ValidationUtils`（编号格式）、`java.time`（`LocalDate`/`LocalDateTime`/`ChronoUnit`）、`BigDecimal` / `RoundingMode`，不依赖仓储、服务或 UI。 ③ 它由 `BorrowService.borrowBook`（新建）、`BorrowService.returnBookInternal`（`markReturned`）、`CsvBorrowRecordRepository.load`（`restore`）创建/修改，由 `ViewFormatter`、Service 查询和校验器读取。 ④ 它存在是因为借阅状态和罚款规则属于记录本身；不持久化状态字段、只由时间和日期派生，可以避免冗余字段不一致，并让“到期日当天仍正常”这类边界只需在一个方法里定义。

字段与构造：

- `recordId`, `bookId`, `readerId`, `borrowedAt`, `dueDate` 为 `final`；`returnedAt`, `overdueDays`, `fine` 只能通过 `markReturned` 改变。
- 新借记录：`public BorrowRecord(recordId, bookId, readerId, borrowedAt, dueDate)` 委托私有全参构造器：`returnedAt = null`、`overdueDays = 0`、`fine = ZERO_FINE ("0.00")`。
- `restore(...)` 调用同一个私有构造器做恢复校验：ID 格式（`BR` / `B` / `R` + 6 位数字）、`borrowedAt`/`dueDate` 非空且 `dueDate` 不早于 `borrowedAt.toLocalDate()`、`borrowedAt`/`returnedAt` 截断纳秒；`fine` 非空、非负、scale ≤ 2。
  - 未归还（`returnedAt == null`）：要求 `overdueDays == 0`，`fine.compareTo(BigDecimal.ZERO) == 0`，否则 `ValidationException("未归还记录的逾期天数必须为 0")` / `"未归还记录的罚款金额必须为 0.00"`。
  - 已归还：`returnedAt` 不早于 `borrowedAt`；`expectedOverdueDays = calculateOverdueDays(dueDate, returnedAt)`，要求 `overdueDays == expectedOverdueDays`，否则 `"逾期天数与应还日期、归还日期不一致"`；`fine.setScale(2, RoundingMode.UNNECESSARY)`。
- `calculateOverdueDays(dueDate, returnAt)`：`long days = ChronoUnit.DAYS.between(dueDate, returnAt.toLocalDate()); return days <= 0 ? 0 : Math.toIntExact(days);`。
- `markReturned(returnAt, dailyFineRate)`：已归还抛 `IllegalArgumentException("该借阅记录已经归还，不能重复归还")`；`returnAt == null` 报错；`dailyFineRate == null || signum() < 0` 报错；`effectiveReturnAt = returnAt.withNano(0)`；早于 `borrowedAt` 抛 `"归还时间不能早于借出时间"`；`days = calculateOverdueDays(dueDate, effectiveReturnAt)`；赋值 `returnedAt`、`overdueDays`；`fine = dailyFineRate.multiply(BigDecimal.valueOf(days)).setScale(2, RoundingMode.HALF_UP)`。
- 派生方法：`isOverdue(today)` = `returnedAt == null && today.isAfter(dueDate)`；`statusOn(today)`：`returnedAt != null` → `RETURNED`，否则 `today.isAfter(dueDate)` → `OVERDUE`，否则 `BORROWED`；`overdueDaysOn(today)`：已归还返回固化的 `overdueDays`，未归还且 `today.isAfter(dueDate)` 返回 `ChronoUnit.DAYS.between(dueDate, today)` 的 int 值，否则 0；`isReturned()` 就是 `returnedAt != null`；`copy()` 用全参构造器复制一份（同时再次经过校验）。
- 边界例子：2026-01-01 借、期限 30 天 → `dueDate = 2026-01-31`；01-31 当天 `today.isAfter(dueDate)` 为 false（借阅中），归还 `DAYS.between(2026-01-31, 2026-01-31) = 0`，`fine = 0.00`；02-01 归还 → 1 天 × 0.50 = 0.50；02-03 归还 → 3 天 × 0.50 = 1.50。若配置 `fine.daily-rate=0.00`，逾期天数照算但 `fine = 0.00`。

---
## 5. 答辩问题库（按主题分组，共 60+ 题）
> 用法：遮住答案自己说一遍，再看“追问”想第二步。答案都对应实际代码；被追问到不确定的地方，回到源码或坦诚说明边界（见第 7 节）。
### A. 项目与需求
**A1. 为什么选图书馆管理系统？**
答：这是课程设计题目中难度较高的一题，业务贴近日常，实体关系（图书、读者、借阅记录）清楚，又天然包含库存同步、跨文件一致性、逾期与时间计算这些可以体现面向对象设计的点；同时需求明确限定单机控制台、零第三方依赖，适合个人在课程周期内把重点放在分层、正确性和稳定性上，而不是环境或框架。 追问：如果重做，你会保留哪些设计？——分层、构造器注入、可注入 Clock、保存单元与回滚。
**A2. 这个项目最核心的难点是什么？**
答：不是界面，而是**多实体的一致性**。借书/还书同时改图书库存和借阅记录，必须保证两个 CSV 一起成功或一起回滚；启动加载时必须检查库存等式、ISBN 唯一、未归还记录不引用已删除对象等跨文件不变量；逾期和罚款还与“业务日期、到期日边界、配置变更不回溯”有关。 追问：你怎么证明失败时不会留下脏数据？——说明 `snapshot`/`restore`、`CsvFileTransaction` 的备份回滚，以及 `ViewFormatter` 的“操作失败，数据未修改”。
**A3. 系统有哪些功能？**
答：管理员端有图书管理（新增、列表、查询、修改、逻辑删除）、读者管理（注册、列表、查询、修改、逻辑删除）、借阅管理（办理借书、办理还书、借阅记录查询）；读者端有查询/浏览图书、借书、还书、我的当前借阅、我的历史记录。所有写操作立即持久化到 `books.csv`、`readers.csv`、`borrow-records.csv`，启动自动加载，配置可覆盖借阅上限/期限/每日罚款。 追问：读者端怎么进入？——输入读者编号，不存在或已删除提示后返回主菜单。
**A4. 哪些功能是明确不做的？**
答：不包含数据库、Spring/Quarkus 等框架、Web 或 Swing/JavaFX 图形界面、登录密码/会话/加密/权限认证、预约/续借/罚款支付/退款/信用分、多用户并发、网络服务/REST API、多模块/微服务/消息队列/缓存，以及 CSV 之外的导入导出格式。角色选择只是控制台流程模拟，不是安全边界。 追问：为什么不做登录？——题目范围不要求，且控制台角色选择不是真正安全边界；做了反而超出课程设计范围，需要先更新项目规范。
**A5. 这个项目里有哪些超出“能跑就行”的工程化设计？**
答：`Clock` 注入让时间可测试；`FileCommitCoordinator` 接口和包私有的 `FileReplacer` 让保存过程可替换/可注入故障；所有写操作前 `snapshot`、异常 `restore`；`CsvFileTransaction` 的临时文件 + 备份 + 原子替换 + 逆序回滚；启动时 `LibraryIntegrityValidator` 跨文件校验；`LibraryException` 三层受控异常；`ConsoleIO` 抽象使交互可以用脚本化输入测试。这些都在 AGENTS 规范要求内，不是额外加的功能。 追问：哪一处最能体现你的理解？——例如 `CsvFileTransaction` 三阶段失败路径，或 `BorrowRecord` 的到期日边界与归还固化。
**A6. 为什么用 CSV 而不是数据库或 JSON？**
答：课程规范要求纯 JDK、零运行时第三方依赖、不使用数据库，CSV 是唯一指定的持久化格式。好处是文件可读、可以直接观察和演示重启恢复，也逼着我们自己处理转义、解析、校验和原子替换；代价是没有并发控制和索引，查询需要全量加载与扫描，只适合单进程、课程规模的数据。 追问：CSV 的缺点是什么？——并发写会互相覆盖、每次保存要全量重写、查询 O(n)、解析要自己保证 RFC 4180 语义。
### B. 面向对象设计
**B1. 封装在这个项目里体现在哪？**
答：实体字段全部 `private`，`availableCopies`、`overdueDays`、`fine` 没有 public setter，只能通过 `borrowCopy()`、`returnCopy()`、`updateInfo()`、`markDeleted()`、`markReturned()` 等领域方法改变；仓储对外返回 `copy()`，`put` 也存副本，UI 和调用方拿到的都是副本，无法绕过服务直接改仓储内部对象；服务还通过 `snapshot`/`restore` 保护失败回滚。 追问：`BorrowRecord.overdueDays` 没有 setter，加载 CSV 时怎么恢复？——`restore` 走私有全参构造器做一致性校验后赋值，不是 setter。
**B2. 抽象体现在哪？**
答：`BookRepository`、`ReaderRepository`、`BorrowRecordRepository` 抽象了存储操作；`FileCommitCoordinator` 抽象了多文件保存单元，服务不感知 CSV、临时文件、备份；`ConsoleIO` 抽象了控制台读写，测试可以用 `StringReader`/`PrintWriter`；`InputReader` 把行输入、重试、EOF 信号封装起来；服务层把用例封装成 `borrowBook`、`returnBookForReader` 这样的业务方法，UI 不需要知道规则细节。 追问：抽象的好处是什么？——替换实现和测试替身不用改调用方，例如 `FileCommitCoordinator` 可以换成会失败的测试实现。
**B3. 继承在这个项目里用在哪？**
答：主要是异常体系：`ValidationException`、`BusinessException`、`DataAccessException` 都继承 `LibraryException`，`LibraryException` 继承 `RuntimeException`，UI 可以统一 `catch (LibraryException e)`，需要区分时用 `instanceof DataAccessException`；测试的 `MutableClock` 继承 `java.time.Clock`。除此之外项目刻意少用继承，实体之间没有“基类 Entity”，主要靠组合。 追问：为什么不给 Book/Reader 抽一个基类？——字段和行为差异大，抽基类只会增加耦合和继承层级，组合更直接（规范也要求优先组合）。
**B4. 多态体现在哪？**
答：变量声明为接口类型、运行时指向实现：`BookRepository` 变量实际是 `CsvBookRepository`、`FileCommitCoordinator` 变量实际是 `CsvFileTransaction`、`ConsoleIO` 变量实际是 `StreamConsoleIO`；`ViewFormatter.printError` 对 `LibraryException` 统一处理，再用 `instanceof` 区分是否 `DataAccessException`；异常捕获也利用了父类引用捕获子类异常。 追问：如果测试要模拟保存失败怎么办？——注入实现 `FileCommitCoordinator` 的测试替身，或在 `CsvFileTransaction` 同包测试里注入抛 `IOException` 的 `FileReplacer`。
**B5. 为什么这些地方用接口而不是抽象类？**
答：仓储、保存协调器、控制台 IO 都只有行为契约，没有需要共享的字段或实现；Java 只支持单继承，接口更轻、更容易做测试替身；实现类本身也可以 `final`。抽象类更适合有共享状态/模板方法的场景，本项目暂时没有这种需求。 追问：接口可以有默认方法吗？——Java 8+ 可以，但本项目一个 `default` 方法都没用，因为接口只定义契约，公共逻辑放在工具类或具体实现里。
**B6. 哪里体现了“组合优于继承”？**
答：三个 Service 通过构造器组合仓储、`Clock`、`FileCommitCoordinator`；`AdminMenu`、`ReaderMenu` 组合 Service 和输入输出；`ConsoleApp` 组合三个 Service 并创建子菜单；`CsvBookRepository` 组合 `Map` 与 `CsvUtils`。复用通过委托完成，没有为了复用而造继承树。 追问：`FileReplacer` 为什么是接口而不是继承 `CsvFileTransaction`？——替换动作是独立的一步策略，函数式接口 + 方法引用 `CsvFileTransaction::moveReplacing` 更小、更容易注入故障。
**B7. 为什么仓储返回 `copy()` 而不是内部对象？**
答：如果 `findById` 直接返回仓储 `LinkedHashMap` 里的对象，调用方就能绕过服务调用 `book.borrowCopy()` 或 `book.markDeleted(...)` 改库存/状态，破坏业务规则且不落盘；所以 `findAll`、`findById`、`snapshot` 都返回副本，`put` 存入副本，`prepareWrite` 只读当前副本。代价是每次查询有对象复制开销，但课程规模下可以接受。 追问：`copy()` 是浅拷贝还是深拷贝？——字段里都是不可变类型（`String`、`LocalDate`、`LocalDateTime`、`BigDecimal`、枚举），复制字段即足够，不需要额外克隆这些值对象。
**B8. 校验为什么分布在模型、服务、仓储、UI 多层？**
答：每层职责不同：UI/`InputReader` 负责按行读取、非空重试、整数范围重试、确认解读；模型构造器和领域方法负责字段格式与自身不变量（如 `totalCopies` 1–9999、`0 ≤ availableCopies ≤ totalCopies`、已归还记录时间与逾期天数一致）；服务层负责需要跨实体或业务状态的规则（存在/状态、ISBN 全库唯一、借阅上限、逾期停借、库存、删除限制）；仓储负责 CSV 语法/表头/列数/重复 ID 与字段解析；启动校验器负责跨文件关系。这样即使绕过 UI 直接调服务，规则也不会失效。 追问：那为什么模型里还抛 `IllegalArgumentException`？——那是对编程错误的防御性检查（正常路径已被服务提前拦截），与面向用户的 `BusinessException` 分开。
**B9. 你认为这个项目有没有“上帝类”？怎么避免的？**
答：没有。`BookService`、`ReaderService`、`BorrowService` 按实体/用例拆分，跨实体的借书还书集中在 `BorrowService`；`LibraryIntegrityValidator` 只做启动校验；UI 的 `AdminMenu`、`ReaderMenu`、`ViewFormatter`、`TableFormatter` 各管展示；`CsvFileTransaction` 只管提交。每个类的方法都不长，菜单打印与业务流程分离。 追问：`BorrowService` 同时管借书、还书、查询，会不会太大？——它对应“借阅”这个内聚的领域边界，且跨实体流程集中在这里避免 Service 循环依赖；如果继续增长可以再拆借阅规则计算类或查询类。
**B10. 如果让你用多态替代 switch，你会怎么改？会不会炫技？**
答：`BorrowStatus` 已经是枚举，状态判断在 `BorrowRecord.statusOn` 里；管理员筛选状态的 `switch` 只是把输入编号映射为枚举，行数很少且清晰，没必要引入策略接口。真正值得抽象的是保存策略（已经有 `FileCommitCoordinator`）和输入输出（已经有 `ConsoleIO`）。设计模式应该服务于隔离变化，不是为了多用几个接口。 追问：你能举一个确实用组合/接口隔离变化的例子吗？——`CsvFileTransaction(FileReplacer)` 与 `ConsoleIO`。
### C. Java 语言与工具
**C1. Java 和 C++、C# 相比，你感觉最大的区别是什么？**
答：从 C#/C++ 视角，Java 编译成 `.class` 字节码在 JVM 上运行，内存靠垃圾回收，没有手动 `delete`；类型系统是“单继承 + 多实现接口”；字符串用 `.equals()` 比较内容；没有属性语法，用 getter 和 record accessor；所有受控异常在本项目里继承 `RuntimeException`（unchecked）；还有 `record`、`switch` 表达式等现代语法。C++ 有析构和值语义、C# 有属性和 `decimal`，在 Java 里分别要换成 try-with-resources/GC、getter、`BigDecimal`。 追问：你最容易踩的坑？——用 `==` 比较字符串、金额用 `double`、直接 `LocalDate.now()`。
**C2. JDK、JRE、JVM 有什么区别？**
答：JVM 执行字节码并管理内存；JRE 是 JVM + 标准类库，能运行程序；JDK 是 JRE + 开发工具（`javac`、`jar` 等）。本项目用 JDK 17 编译，`pom.xml` 用 `<release>17</release>` 固定语言和 API 级别；运行时用 `java -jar`。答辩机上装了 JDK 17 就能同时编译和运行。 追问：JAR 和 exe 有什么区别？——JAR 是包含 `.class` 和 `MANIFEST.MF` 的 zip 包，需要 JVM 运行，跨平台。
**C3. 为什么 `mvn clean package` 出来的 JAR 能直接 `java -jar`？**
答：`pom.xml` 的 `maven-jar-plugin` 在 manifest 里写了 `<mainClass>com.library.Main</mainClass>`，`finalName` 是 `library-management-system`，所以产物是 `target/library-management-system.jar`；运行时依赖为零（JUnit 是 `test` 作用域），不需要额外 classpath。`mvn package` 默认会先跑测试（surefire），`clean` 会先清空 `target/`。 追问：如果 JUnit 是 compile 作用域会怎样？——会被打进 JAR 或需要运行时依赖，违背零运行时依赖约定。
**C4. String 的 `==` 和 `equals` 有什么区别？项目里怎么用？**
答：`==` 比较引用是否指向同一个 String 对象，`.equals()` 比较内容。项目里用户输入、参数、编号都用内容比较：`"--data-dir".equals(args[0])`、`"0".equals(readerId)`、`"y".equalsIgnoreCase(...)`、`"-".equals(isbnInput)`、`isbn.equals(other.getIsbn())`；常量放在左边避免左值为 `null`。枚举用 `==` / `!=`，因为枚举常量是单例。 追问：`"abc".toLowerCase()` 后比较为什么用 `Locale.ROOT`？——避免土耳其语等区域设置导致 `I` 大小写转换异常，保证结果确定。
**C5. 为什么金额用 `BigDecimal` 不用 `double`？**
答：`double` 是二进制浮点，`0.50` 这类十进制小数无法精确表示，累加/乘法会产生误差，罚款对不上账；`BigDecimal` 用十进制精确表示，项目用 `new BigDecimal("0.50")` 字符串构造，比较用 `compareTo`/`signum`，乘法后用 `setScale(2, RoundingMode.HALF_UP)` 保留两位小数。可以类比 C# 的 `decimal`。 追问：`BigDecimal.equals` 和 `compareTo` 有什么区别？——`equals` 比较值和 scale（`0.5` 不等于 `0.50`），`compareTo` 只比较数值；项目判断 0 用 `compareTo`。
**C6. List 和 Map 有什么区别？项目里分别用在哪？**
答：`List` 是有序、可重复的序列，按索引访问；`Map` 是键值映射，键唯一，按键查找。项目里仓储内部用 `Map<String, Book>` 按 `bookId` 存对象，查找 O(1) 平均；对外 `findAll()` 返回按编号排序的 `List` 副本；`BorrowService` 查询用 `ArrayList` 收集结果再 `List.copyOf`；校验器用 `Set` 做去重约束。 追问：为什么对外不直接返回 Map？——UI 需要排序列表，且 `List.copyOf` 可以返回不可变视图，避免调用方改内部集合。
**C7. `HashMap` 和 `LinkedHashMap` 有什么区别？项目为什么用 `LinkedHashMap`？**
答：`HashMap` 不保证遍历顺序；`LinkedHashMap` 在哈希表基础上维护插入顺序（或访问顺序），遍历稳定可预测。仓储内部用 `LinkedHashMap` 保存按加载/写入顺序的对象，便于调试和稳定遍历；`findAll()` 仍然按 `bookId` 排序后返回，所以输出顺序更不依赖 Map 实现。`LibraryIntegrityValidator` 的临时索引不需要顺序，所以用 `HashMap`。 追问：`LinkedHashMap` 线程安全吗？——不保证，项目是单进程单线程控制台，没有并发访问。
**C8. 为什么用 `ArrayList` 而不是 `LinkedList`？**
答：项目里的列表用于遍历、过滤、排序和复制，`ArrayList` 基于动态数组，随机访问和遍历缓存友好，尾部追加均摊 O(1)；`LinkedList` 每个元素有节点开销，随机访问 O(n)，在这个场景没有优势。项目数据量是课程规模，`ArrayList` 更简单直接。 追问：`List.copyOf(result)` 返回的是什么？——不可变列表，尝试 `add` 会抛 `UnsupportedOperationException`。
**C9. Java 的 checked 和 unchecked 异常有什么区别？为什么你们都用 unchecked？**
答：checked 异常继承 `Exception` 但不是 `RuntimeException`，编译器强制方法声明 `throws` 或 `try/catch`；unchecked 继承 `RuntimeException`，不强制捕获。项目让 `LibraryException` 继承 `RuntimeException`，三个子类表示校验、业务、数据访问错误，这样服务方法签名不用层层写 `throws`，UI 在子菜单统一捕获并展示中文提示，`Main` 在启动阶段兜底。 追问：那怎么避免吞异常？——只捕获能处理的层；包装异常保留 `cause`；`Main` 的兜底也打印简洁错误并返回非零；不在业务代码 `catch (Exception e) {}`。
**C10. `final` 在 Java 里是什么含义？项目里用在哪？**
答：`final` 修饰类表示不可继承；修饰方法表示不可重写；修饰字段表示只能赋值一次（引用不可变，但对象内部仍可能可变）；修饰局部变量表示不可重新赋值。项目里 `Book`、`Reader`、`BorrowRecord`、`CsvUtils` 等是 `final class`；`bookId`、`readerId`、`registeredDate`、`borrowedAt`、`dueDate` 和 Service 的仓储/时钟依赖都是 `final` 字段；`static final` 用作常量。 追问：`private final Map<String, Book> books = new LinkedHashMap<>();` 还能 `put` 吗？——能，`final` 只保证引用不变，Map 内容仍可通过 `put`/`clear` 修改；本项目仓储内部就是这样保存实体副本的。
**C11. Java 的 enum 和 C# 的 enum 有什么区别？**
答：C# enum 本质是整数常量；Java enum 是完整的类，可以有字段、构造器和方法，每个常量是一个单例对象。项目 `BorrowStatus` 有 `displayName` 字段和 `getDisplayName()`，`BORROWED("借阅中")`、`OVERDUE("逾期未还")`、`RETURNED("已归还")`；`BookStatus`、`ReaderStatus` 也带中文显示名。枚举可直接用于 `switch`，比较用 `==`。 追问：CSV 里怎么存枚举？——存 `name()`（`ACTIVE`/`DELETED`），读取用 `valueOf`；界面显示用 `getDisplayName()` 输出中文。
**C12. Java 接口可以有默认方法吗？项目里用了吗？**
答：Java 8 起接口可以有 `default` 和 `static` 方法。本项目接口（三个 Repository、`FileCommitCoordinator`、`ConsoleIO`）全部是抽象方法，没有默认方法；因为接口只定义契约，没有需要共享的实现，测试替身也只需要实现这几个方法。共享逻辑放在工具类（`ValidationUtils`、`CsvUtils`）或具体实现中。 追问：如果以后多个实现需要共享逻辑怎么办？——可以抽抽象类（模板方法）或组合工具类，而不是滥用默认方法。
**C13. Java 有析构函数吗？GC 和 C++ 的析构/RAII 有什么区别？**
答：Java 没有 C++ 那种确定性析构函数，对象不可达后由垃圾回收器自动回收内存；不能依赖回收时机释放文件句柄/锁。项目用 `try-with-resources` 关闭 `Reader`（`ConfigLoader.load`），文件写入用 `Files.writeString`（方法内部关闭），不需要手动 `finally`。可以类比 C# 的 `using`/`IDisposable`。 追问：为什么不依赖 `System.gc()`/`finalize` 释放资源？——不可靠、不可控，资源管理应显式关闭。
**C14. `static` 在 Java 里是什么？项目里哪些是 static？**
答：`static` 成员属于类而非实例，无需创建对象即可访问；`static final` 是类常量。项目里 `Main.main`、`BusinessRules.defaults()`、`IdGenerator.nextId`、`ValidationUtils.requireText/normalizeIsbn/normalizeEmail/...`、`CsvUtils.readTable/render/escape`、`LibraryIntegrityValidator.validate`、内部工具 `normalizeId`/`emptyToNull` 都是静态的；`static final` 常量如 `DEFAULT_MAX_ACTIVE_LOANS`、`ZERO_FINE`。项目不用静态可变状态保存业务数据，数据都在实例/仓储里。 追问：为什么不把 Service 也写成静态工具类？——那样无法注入不同仓储/时钟/协调器，也难以测试和替换，违背面向对象和依赖注入。
**C15. `record` 是什么？项目里哪些用了 record？**
答：`record` 是 Java 16+ 的不可变数据载体，自动生成全参构造器、访问器（如 `keyword()`）、`equals`/`hashCode`/`toString`；可以在紧凑构造器里校验/规范化。项目里 `BusinessRules`（规则配置，校验范围并规范化金额）、`BookSearchCriteria`/`ReaderSearchCriteria`（查询条件，trim 并把 null 变空串）、`CsvFilePayload`（待提交文件内容）、`CsvUtils.CsvRow`（行号 + 不可变字段列表）都是 record。C# 也有 record，概念相近。 追问：record 能有 setter 吗？——不能，字段是 final 的，符合不可变值对象的定位；需要变化时创建新对象。
**C16. 项目里怎么用 `Optional`、泛型和不可变集合？**
答：泛型用于容器和接口签名，如 `List<Book>`、`Map<String, Book>`、`Optional<Book>`，编译期类型安全；`Optional` 只用于可能缺失的返回值（`findById`、`findBookIncludingDeleted`），不用于字段或参数；对外集合返回 `List.copyOf(...)`，`CsvRow` 紧凑构造器对 `fields` 做 `List.copyOf`，防止外部修改；不返回 `null` 集合，空结果返回空列表。 追问：`Optional.orElseThrow` 和 `orElse` 有什么区别？——前者为空时抛异常（项目会传 `BusinessException` 构造的 supplier），后者为空时返回默认值。
**C17. 项目里怎么用 JUnit 5 测试？**
答：测试类放在 `src/test/java/com/library` 对应包下，用 `junit-jupiter`（仅 `test` 作用域）；用 `@Test` 标记用例、`@TempDir` 给每个用例独立数据目录（不碰真实 `data/`）、`@DisplayName` 写可读名称，断言用 `Assertions`（如 `assertEquals`、`assertThrows` 同时验证异常类型和消息）。时间相关用例通过 `TestFixture` 注入 `MutableClock`（固定初始时钟，可 `plusDays`），并用 `TestFixture.reload` 模拟重启后重新加载；故障回滚用例可注入会抛异常的 `FileCommitCoordinator` 或 `FileReplacer`。仓库已有对应测试类，实际结果以你运行 `mvn clean test` 为准，不能背“全部通过”。
### D. 业务规则
**D1. 借书时依次校验哪六条规则？顺序能变吗？**
答：按 `BorrowService.borrowBook` 实际顺序：① 读者编号非空、存在且 `ACTIVE`；② 图书编号非空、存在且 `ACTIVE`；③ 该读者对该图书没有未归还记录；④ 该读者没有任何逾期未还记录；⑤ 该读者未归还记录数 `< rules.maxActiveLoans()`；⑥ 图书 `availableCopies > 0`。顺序是需求规定的，只报告第一个不满足的规则，提示要具体；代码里重复借阅检查在逾期检查之前，逾期检查在一次遍历中同时统计 `activeCount`，遇到第一个逾期就抛出。 追问：为什么“重复借同一本”放在“逾期停借”前面？——这是规范固定顺序；例如读者既逾期又重复借同一本，用户会先看到“已借阅且尚未归还”。
**D2. 借阅上限怎么算？边界在哪？**
答：只统计该读者**未归还**的记录（`!record.isReturned() && record.getReaderId().equals(readerId)`），不管是否逾期（但逾期会在上限检查前先被拒绝）；当 `activeCount >= rules.maxActiveLoans()` 时抛错，默认上限是 5，所以第 5 本成功、第 6 本失败。上限值从 `BusinessRules` 读取，不在代码里硬编码 5，改配置只影响新的借阅判断。 追问：如果配置 `borrow.max-active=1`，已经借了 2 本的历史数据会怎样？——加载不校验上限，只校验未归还记录数/库存/唯一性；再次借书时 `activeCount >= 1` 会被拒绝，历史记录不回溯。
**D3. 为什么重复借同一本书要单独校验？**
答：业务规则要求“同一读者对同一图书最多只能有一条未归还记录”，避免一个读者用多个记录占同一本书的库存，也让“还书”和库存等式更清晰；`BorrowService` 遍历 `allRecords` 检查 `!isReturned && readerId && bookId`，`LibraryIntegrityValidator` 还用 `activePairs` 在加载时检查同类约束。错误消息带读者编号、书名、图书编号。 追问：同一读者还了之后再借同一本可以吗？——可以，校验只看**未归还**记录；已归还记录保留为历史。
**D4. 存在逾期记录为什么暂停借阅？**
答：规则 4：只要该读者有任何一条未归还记录满足 `today.isAfter(dueDate)`，就抛出 `BusinessException("借阅失败：读者 ... 存在逾期未还记录（recordId，图书 bookId），请先归还后再借阅")`，让他先处理逾期；到期日当天不算逾期（`isAfter` 严格大于）。 追问：读者还清逾期记录后能立刻再借吗？——可以，只要还清后没有新的逾期、未超上限、库存足够；上限统计的是剩余未归还数。
**D5. 到期日当天归还算逾期吗？**
答：不算。`isOverdue(today)` 用 `today.isAfter(dueDate)`，`dueDate` 当天为 false，状态是 `BORROWED`；归还时 `overdueDays = max(0, DAYS.between(dueDate, returnAt.toLocalDate()))`，当天归还为 0 天、`fine = 0.00`。次日归还才是 1 天，罚款 0.50 元（默认费率）。应还日期 `dueDate = 借出日期 + loanPeriodDays`，默认 30 天。 追问：如果借出时间是 23:59:59，归还时间是到期日 00:00:01，算逾期吗？——按代码只看日期，`returnAt.toLocalDate()` 仍是到期日，0 天；逾期按自然日算，不按 24 小时。
**D6. 逾期天数和罚款的公式是什么？舍入怎么处理？**
答：归还时 `overdueDays = max(0, ChronoUnit.DAYS.between(dueDate, returnAt.toLocalDate()))`，`fine = dailyFineRate × overdueDays`，用 `BigDecimal` 计算并 `setScale(2, RoundingMode.HALF_UP)` 保留两位小数；默认 `0.50` 元/天，所以逾期 1 天 0.50、3 天 1.50。未归还时界面上的逾期天数按 `max(0, DAYS.between(dueDate, today))` 实时算，但罚款列显示 `-`，不写回文件。 追问：为什么用 `HALF_UP`？——规范要求的四舍五入方式；`BigDecimal` 必须显式指定精度和舍入，不能依赖默认行为。
**D7. 为什么罚款在归还时固化，而不是实时计算？**
答：罚款是归还时形成的历史事实：同一条记录在归还那一刻按**归还时生效的费率**算出 `overdueDays` 和 `fine` 后固化，不应随后续日期或配置变化而改变；`returnedAt`、`overdueDays`、`fine` 在归还时写入 CSV，未归还记录只存 `null`、0、0.00，界面实时显示但不变更存储。加载校验会检查已归还记录的 `overdueDays` 是否与 `dueDate`/`returnedAt` 一致、`fine` 非负且最多两位小数，但**不**要求 `fine` 等于当前费率乘天数，因为费率可能已经改过（CSV 不保存费率快照）。 追问：如果要求“逾期期间实时显示预计罚款”怎么做？——可以由当前 `rules.dailyFineRate()` × `overdueDaysOn(today)` 显示，但不要写回文件；当前项目未实现该显示，只显示 `-`。
**D8. 修改配置为什么不重算历史记录？**
答：按 AGENTS.md 2.4 的生效范围：借阅上限在每次借书时读取当时配置；借期只影响之后新借阅的 `dueDate`；罚款在归还时按当时生效的 `fine.daily-rate` 计算并固化，已归还记录的 `overdueDays`、`fine` 永不重算。已有记录的 `dueDate`、`returnedAt`、`overdueDays`、`fine` 都存在 CSV 里，加载时不会按当前配置重算；所以修改配置不会改写历史记录。 追问：如果老师要求“改配置后旧记录也按新规则重算”怎么办？——那是需求变更，需要更新规范、设计文档、校验器和迁移/重算逻辑，当前明确不做。
**D9. 删除图书的条件和动作是什么？**
答：`BookService.deleteBook` 先 `requireActiveBook`（存在且 `ACTIVE`），再统计该图书未归还记录数 `activeLoanCount`；`> 0` 就抛 `BusinessException("删除失败：图书 ...《...》仍有 N 本未归还，不能删除")`；否则复制对象并 `markDeleted(0)`，把 `status` 置为 `DELETED`、`availableCopies` 置 0，保留 `totalCopies` 与 `isbn`，`put` 后立即提交 `books.csv`。已删除图书不能再修改、删除、借阅，查询默认不显示，但历史借阅记录仍能解析书名。 追问：为什么保留 ISBN？——已删除图书仍占用 ISBN（唯一性检查包含全部图书，包括已删除），用于历史追溯；补发同 ISBN 新书会被拒绝。
**D10. 删除读者的条件是什么？**
答：与图书类似：读者必须存在且 `ACTIVE`，并且没有任何未归还记录（`activeLoanCount == 0`），否则抛 `BusinessException("删除失败：读者 ...（姓名）仍有 N 本未归还，不能删除")`；成功后 `markDeleted(0)` 把状态置为 `DELETED`，保留编号、姓名等历史信息。已删除读者不能再修改、删除、借书；管理员仍可通过 `findReaderIncludingDeleted` 在历史借阅记录中看到姓名。 追问：已删除读者还能进入读者端吗？——不能，`ConsoleApp.enterReaderMenu` 用 `getActiveReader` 会提示“读者已删除，无法操作”并返回主菜单。
**D11. 修改馆藏总数的规则是什么？**
答：`BookService.updateBook` 先检查总数 1–9999，再检查 `totalCopies >= activeLoans`，否则抛业务错误“修改失败：图书 ... 当前有 N 本未归还，馆藏总册数不能少于 N”；通过后 `Book.updateInfo` 重新计算 `availableCopies = newTotalCopies - activeLoanCount`。总数可以调增也可以调减，但不能低于当前未归还数；库存变化立即写入 `books.csv`，不影响借阅记录的 `dueDate`。 追问：如果书全部借出（available=0）还能把总数改小吗？——只要不小于未归还数（例如总 2、借 2，改为 2 合法；改为 1 不合法）。
**D12. 修改读者邮箱时，“不修改”和“清空”怎么区分？**
答：UI 层在 `AdminMenu.updateReader` 里：直接回车（`emailInput.isEmpty()`）保留 `current.getEmail()`；输入 `-` 时传 `null`；其他输入作为新邮箱。服务层 `updateReader` 把参数传给 `Reader.updateContact` → `ValidationUtils.normalizeEmail`，空串或 `null` 都规范化为 `null`（清空），非空则 trim 并校验长度和格式；CSV 里 `null` 写空字符串。图书 ISBN 的修改也是同样的“回车保持、`-` 清空”语义。 追问：如果直接调服务层传空串给 `updateReader` 会怎样？——会被当作清空邮箱，而不是保持；保持逻辑在 UI 层，服务层只接收最终值，这种设计让服务 API 语义简单明确。
**D13. 为什么逻辑删除而不是物理删除？**
答：借阅记录要长期保留并引用图书编号/读者编号；如果物理删除，历史记录会出现悬空引用或无法显示书名/姓名，ISBN 也会被释放导致重复；逻辑删除把状态置为 `DELETED`，查询默认隐藏、业务操作拒绝，但历史记录仍能通过 `findBookIncludingDeleted`/`findReaderIncludingDeleted` 显示名称。图书删除时还保留总数与 ISBN，读者删除保留资料。 追问：逻辑删除的数据会越积越多吗？——会，查询/操作每次都会过滤 `ACTIVE`，课程规模没问题；如果数据很大可以归档或加索引，当前不做。
**D14. 为什么借阅记录不存 `status` 字段？**
答：状态是 derived（派生的）：`returnedAt != null` 就是已归还；否则 `today.isAfter(dueDate)` 为逾期未还，否则借阅中。如果存一个 `status` 字段，时间推进（比如到了第二天）后文件里的状态就会过期，或者需要定时更新文件；不存状态只需要在查询时用当天日期算一次，`BorrowStatus` 枚举只负责中文显示。CSV 只存 `returned_at`、`overdue_days`、`fine` 等事实字段。 追问：管理员筛选“借阅中”为什么不包括逾期？——因为 `statusOn(today)` 三态互斥：`BORROWED` 要求 `today ≤ dueDate`，`OVERDUE` 是单独一态；要查全部未归还目前只能查“全部”或分别查，这一点需求里也说明了。
**D15. 借书成功后，内存和磁盘分别发生了什么？**
答：内存里 `recordRepository.put(record)` 新增一条 `BR` 开头的记录，`bookRepository.put(updatedBook)` 把该书 `availableCopies` 减 1；磁盘上 `commitCoordinator.commit(List.of(bookRepository.prepareWrite(), recordRepository.prepareWrite()))` 把 `books.csv` 和 `borrow-records.csv` 作为同一个保存单元写入临时文件、备份并替换；成功后返回记录副本，调用方拿到成功结果时两个文件已经更新。失败则恢复两个内存快照并依赖协调器回滚磁盘。 追问：为什么先 `put` 再 `commit`，而不是先写文件？——仓储的 `prepareWrite()` 从内存集合生成完整文件内容，所以要先改内存；如果提交失败再由 `restore` 恢复，顺序保证内存和磁盘最终一致。
**D16. 读者端怎么防止归还别人的书？**
答：`ReaderMenu.returnBook()` 调用 `borrowService.returnBookForReader(reader.getReaderId(), recordId)`；`returnBookForReader` 先规范化当前读者编号并检查非空，再调用 `returnBookInternal(recordId, actor)`，内部检查 `requiredReaderId != null && !existing.getReaderId().equals(requiredReaderId)` 时抛 `BusinessException("归还失败：不能归还其他读者的借阅记录 " + recordId)`。管理员端 `returnBook(recordId)` 传 `requiredReaderId = null`，不受此限制。 追问：如果记录编号不存在呢？——先报“借阅记录不存在”，再检查归属；检查顺序在代码里是固定的。
**D17. 读者怎么查看自己的借阅记录？别人能看吗？**
答：`Main` 选 `2. 读者端` 后输入读者编号，`ConsoleApp.enterReaderMenu` 用 `readerService.getActiveReader` 验证正常状态，再创建 `ReaderMenu(reader, ...)`；`ReaderMenu` 的 `4. 我的当前借阅` 调用 `borrowService.listCurrentLoans(reader.getReaderId())`（未归还记录，含借阅中与逾期），`5. 我的历史记录` 调用 `listReaderHistory(reader.getReaderId())`（该读者全部记录，含已还）。UI 只传当前读者的编号，服务按编号过滤；管理员端可以按读者编号/图书编号/状态筛选全部记录。 追问：读者端能看到其他人吗？——控制台没有认证，输入谁的编号就进入谁的视图，这是流程模拟不是权限系统；但读者端还书接口仍强制归属校验。
### E. 持久化与稳定性
**E1. 三个 CSV 文件分别叫什么？表头是什么？**
答：默认数据目录 `data/` 下是 `books.csv`、`readers.csv`、`borrow-records.csv`；表头分别为 `book_id,isbn,title,author,category,total_copies,available_copies,status`、`reader_id,name,phone,email,status,registered_date`、`record_id,book_id,reader_id,borrowed_at,due_date,returned_at,overdue_days,fine`。表头必须完全一致，否则 `CsvUtils.readTable` 报“数据文件表头不匹配”。格式是 UTF-8 无 BOM、`\n` 换行、日期 `yyyy-MM-dd`、时间 `yyyy-MM-dd'T'HH:mm:ss`、金额两位小数。 追问：`--data-dir` 指定的目录可以不存在吗？——可以，首次保存时 `CsvFileTransaction` 会 `Files.createDirectories(parent)` 自动创建；启动只读时如果文件都不存在就视为空数据。
**E2. CSV 转义规则是什么？解析器怎么处理？**
答：`CsvUtils.escape`：字段为 `null` 写空串；字段包含逗号、双引号、CR 或 LF 时用双引号包裹，内部的 `"` 写成 `""`；其他情况不加多余引号。解析器 `parse` 按 RFC 4180 语义处理带引号字段中的逗号、换行和 `""` 转义，引号内换行统一存为 `\n`，并记录每条记录的起始物理行号；空行、未闭合引号、引号后还有非逗号/换行字符、未加引号字段中间出现引号都会抛带文件路径和行号的 `DataAccessException`。 追问：为什么不用 `String.split(",")`？——无法处理引号内的逗号、转义双引号和换行；自己写状态机虽然长一点，但行为可控、错误信息能带行号，且不引入第三方库。
**E3. 启动加载的顺序和校验是什么？**
答：`Main.run` 先 `ConfigLoader.load`，再依次 `new CsvBookRepository`、`new CsvReaderRepository`、`new CsvBorrowRecordRepository`（每个构造器立即 `load()`：读表、校验表头、逐行检查列数/重复 ID/字段格式/模型构造器不变量），最后调用 `LibraryIntegrityValidator.validate` 检查跨文件不变量；全部通过才创建 Service 和 `ConsoleApp`。任何失败都抛 `LibraryException`，由 `Main` 打印 `[启动失败] ...` 返回 1，不会进入半加载状态，也不会覆盖原文件。 追问：加载时行号是怎么得到的？——`CsvUtils.parse` 给每条记录记录起始物理行号；仓储 catch 到解析异常后用 `row.lineNumber()` 拼进错误消息。
**E4. 跨文件不变量有哪些？**
答：`LibraryIntegrityValidator` 检查：① ISBN 在所有图书（含已删除）中唯一；② 每条借阅记录引用的图书和读者都存在；③ 未归还记录不能引用 `DELETED` 的图书或读者；④ 同一读者对同一图书最多一条未归还记录；⑤ 每本书的 `availableCopies` 等于 `totalCopies` 减未归还记录数，且已删除图书 `availableCopies` 必须为 0；再加上模型构造器层面的 ID 格式、状态与字段组合合法性（未归还记录 `overdueDays=0`、`fine=0.00`，已归还记录时间顺序与逾期天数一致）。这些不变量在正常业务写入时由服务/模型保证，启动时再统一兜底检查手工修改或异常文件。 追问：为什么 ISBN 唯一要包含已删除图书？——规范要求；已删除图书仍保留在文件里用于追溯，释放 ISBN 可能造成历史混淆。
**E5. 数据文件损坏时怎么处理？**
答：`CsvUtils.readTable` 发现表头不匹配抛 `DataAccessException("数据文件表头不匹配：file 第 1 行，期望 ...，实际 ...")`，CSV 语法错误抛 `CSV 格式错误：file 第 N 行：...`；仓储逐行 catch `RuntimeException` 并包成 `"数据文件 file 第 N 行解析失败：" + 原因`；跨文件不一致由 `LibraryIntegrityValidator` 抛 `"数据一致性校验失败：..."` 并带相关编号/图书 ID。`Main` 捕获 `LibraryException` 打印 `[启动失败] ...` 并以退出码 1 退出，不进入主菜单，也不会用空数据覆盖原文件。 追问：如果只有表头没有数据行呢？——合法空数据，返回空列表，不算损坏；0 字节或文件不存在也视为空数据。
**E6. 文件缺失或空文件会怎样？**
答：`CsvUtils.readTable` 对不存在的文件返回空列表，0 字节或全空内容也返回空列表，只有表头时返回去掉表头后的空列表；因此三个 CSV 都不存在时，启动成功、所有列表为空，第一次写操作成功保存时 `CsvFileTransaction` 会 `Files.createDirectories` 创建数据目录并生成带表头的文件。注意：启动阶段只读，不会主动创建空文件。 追问：只写表头不写数据行算合法吗？——算，加载后是空集合；保存后会写成“表头 + 换行”的内容。
**E7. 临时文件、备份、原子替换的流程是什么？**
答：`CsvFileTransaction.commit` 分三阶段：① 对所有目标在同一目录写 `xxx.tmp`（`Files.writeString`，UTF-8，CREATE/TRUNCATE_EXISTING/WRITE），同时检查重复目标、目标是目录、父目录等；② 对已存在的目标复制为 `xxx.bak`（`REPLACE_EXISTING`）；③ 逐个 `replacer.replace(temp, target)`，默认 `moveReplacing` 优先 `Files.move(..., ATOMIC_MOVE, REPLACE_EXISTING)`，遇到 `AtomicMoveNotSupportedException` 回退到普通 `Files.move(..., REPLACE_EXISTING)`。成功删除 `.bak`；替换失败则按逆序用 `.bak` 恢复已替换目标或删除新建目标，再清理临时/备份文件，抛 `DataAccessException`。 追问：为什么先把所有临时文件都写完再替换？——避免写到第二个文件中途失败时已经替换了第一个；先完成准备阶段可以把大部分 I/O 错误挡在替换之前。
**E8. 什么是“多文件逻辑保存单元”？**
答：一次借书或还书同时修改 `books.csv`（库存）和 `borrow-records.csv`（记录），`BorrowService` 把两个 `prepareWrite()` 的结果放进同一个 `List<CsvFilePayload>` 调用 `commitCoordinator.commit`，由 `CsvFileTransaction` 作为一次提交：全部替换成功才算成功，任一失败就回滚所有已替换文件和内存快照；不会出现“库存减了但记录没写入”或反之。图书/读者的单文件写操作则提交一个 payload。 追问：为什么不让 BookRepository 自己写文件、RecordRepository 自己写文件？——那样两个文件无法作为整体回滚，且服务层会被文件细节污染；统一交给 `FileCommitCoordinator` 才能实现原子保存单元。
**E9. 保存失败时，内存和磁盘怎么回滚？**
答：内存：每个写方法在修改前调用 `snapshot()`（实际是 `findAll()` 的副本列表），在 `try` 中执行 `put`/`prepareWrite`/`commit`，catch 到任何 `RuntimeException` 就 `restore(snapshot)` 后重新抛出；磁盘：`CsvFileTransaction` 在替换阶段失败时 `rollback(replaced)` 逆序处理已替换文件（有原件用 `.bak` 复制恢复，没有原件则删除），清理 `.tmp`；回滚成功则清理 `.bak` 并抛 `DataAccessException("保存数据失败，已回滚到操作前状态：...")`，UI 的 `ViewFormatter.printError` 把它显示为 `[错误] 操作失败，数据未修改：...`，程序返回菜单不崩溃。 追问：如果回滚时复制备份也失败呢？——`rollback` 会收集 `IOException` 作为 suppressed，保留同目录 `.bak` 不再清理，并抛“保存数据失败，且回滚未完全成功，请检查同目录 .bak 备份文件：...”；这是需要人工用 `.bak` 核对恢复的极端情况。
**E10. `.tmp` 和 `.bak` 文件会残留吗？**
答：正常成功时 `.tmp` 已被移动为目标文件，`.bak` 在提交成功后由 `cleanupBackups` 删除；失败时会清理 `.tmp`，回滚成功则清理 `.bak`，回滚失败才保留 `.bak` 供人工恢复。`deleteQuietly` 在删除失败时调用 `path.toFile().deleteOnExit()` 兜底；如果进程在提交中途崩溃，可能留下 `.tmp`/`.bak`。加载只读 `books.csv`、`readers.csv`、`borrow-records.csv`，不会把 `.tmp`/`.bak` 当数据加载。 追问：为什么 `.gitignore` 忽略 `*.tmp` 和 `*.bak`？——防止临时/备份文件及崩溃残留被误提交；`data/` 和演示用的 `data-*/` 运行目录本身也被忽略。
**E11. 手动编辑 CSV 文件会生效吗？**
答：会生效，但必须满足所有格式和一致性约束：程序启动时重新读取三个文件，`readTable` 检查表头和 CSV 语法，仓储检查列数、字段格式、重复 ID、`BorrowRecord` 内部一致性，`LibraryIntegrityValidator` 检查跨文件不变量；任何不满足都会启动失败并报错退出 1。运行时程序把数据放在内存里，外部修改不会在运行中被感知，必须退出后修改再重启。演示逾期时应使用复制的数据目录并备份，不要直接改正在运行的数据。 追问：能不能通过改 CSV 伪造借阅记录？——如果字段自洽、库存等式成立、引用有效，加载器无法区分是谁写的；这体现了文件存储没有认证能力（也说明为什么登录/权限不在范围内）。
**E12. 非法输入和 EOF 是怎么处理的？**
答：`ConsoleIO.readLine(prompt)` 在输入流结束（Windows 的 Ctrl+Z 后回车，或管道读完）时返回 `null`；`InputReader.readLine` 把它转成内部 `EndOfInputException`，一直传播到 `ConsoleApp.run()` 的 catch，打印空行和 `输入已结束，系统退出。` 并返回 0。普通非法输入不会抛异常：`readInt` 解析失败或越界时打印 `输入无效，请输入 min 到 max 之间的整数。` 并循环重读；`readNonBlank` 空串时打印 `输入不能为空，请重新输入。` 重读；`confirm` 只有 `y`/`Y` 为真，其他包括回车都算取消；`StreamConsoleIO.readLine` 捕获 `IOException` 返回 `null`（按 EOF 处理）。全程按行读取，不使用 `Scanner.nextInt()`，不会遗留换行。 追问：EOF 发生在子菜单里会怎样？——`EndOfInputException` 是 `RuntimeException`，子菜单的 `catch (LibraryException)` 不会捕获它，它一直传到 `ConsoleApp.run` 正常退出，不会卡死或打印堆栈。
**E13. 程序的退出码有哪些？分别对应什么？**
答：`0` 正常退出（主菜单选 0）或输入结束 EOF；`1` 启动/配置/数据文件致命错误（`Main` 捕获 `LibraryException` 打印 `[启动失败]`），以及未预期的 `RuntimeException`（打印 `[系统错误] 系统发生未预期错误，程序终止。`）；`2` 命令行参数错误（`parseDataDir` 抛 `IllegalArgumentException`，打印 `[参数错误]` 和用法）。`Main.main` 用 `System.exit(run(...))` 返回退出码，`Main.run` 本身返回 int，方便测试。 追问：业务操作失败会退出程序吗？——不会，子菜单 catch `LibraryException` 显示中文提示后继续循环，返回 0 只在正常退出/EOF 时发生。
**E14. 数据目录不可写时会发生什么？**
答：启动阶段如果不写文件可以正常进入菜单（读取已有文件或视为空数据）；第一次写操作时，`CsvFileTransaction` 会在 `Files.createDirectories`/`Files.writeString`/`Files.copy`/`Files.move` 处遇到 `IOException`，捕获后清理临时文件并抛 `DataAccessException("保存数据失败，数据未修改：...")`；服务层 `restore` 恢复内存快照，UI 显示 `[错误] 操作失败，数据未修改：...` 并留在当前菜单，不会崩溃也不会截断正式文件（因为先写 `.tmp`）。 追问：如果目录存在但已有文件是只读的呢？——写 `.tmp` 可能成功，但替换目标或备份时失败，走回滚路径，`.bak`/`.tmp` 会被清理，错误提示同理。
**E15. 为什么不能直接覆盖写正式文件？**
答：如果在写正式文件的过程中失败（磁盘满、权限、进程崩溃），文件会被截断或写成半截，数据丢失且没有回滚依据；而且借书/还书涉及两个文件，直接各自覆盖无法保证两个文件一致。使用“同目录临时文件 + 备份 + 原子替换”可以让正式文件在替换前保持完整，替换失败时还能用备份恢复。`ATOMIC_MOVE` 不受支持时回退普通替换，仍然比直接截断写安全。 追问：为什么不直接在原文件上追加记录？——借书要更新库存和新增记录，还书要改两处，都需要重写；CSV 没有事务日志，全量重写 + 临时替换更适合课程规模。
**E16. 保存失败会不会让内存和磁盘不一致？**
答：服务层的 `snapshot` 在内存修改前保存，`commit` 抛出 `DataAccessException` 后 `restore` 恢复两个仓储的内存副本；`CsvFileTransaction` 保证替换失败时磁盘恢复为操作前状态；因此方法返回失败后，内存和磁盘都回到操作前。若极端情况下磁盘回滚本身失败，异常会带 suppressed 信息，需要人工检查 `.bak`，但正常场景不会出现。 追问：借书时 `nextId()` 之后失败，编号会不会被浪费？——`nextId` 根据当前已有最大编号计算，不预留计数器，失败回滚后没有新记录，下一次仍会生成同一个编号；编号只在记录真正保存后才会被占用。
### F. 设计取舍与追问陷阱
**F1. 为什么不用数据库、JSON、Spring、图形界面或登录？**
答：项目规范明确限定：纯 JDK、零运行时第三方依赖、不使用数据库、单机中文控制台、CSV 持久化；登录/权限、预约续借、罚款支付、Web/GUI、并发等都属于范围外，做了反而违反课程设计边界。CSV 可读、方便演示和检查，也让我们自己实现解析/校验/回滚；控制台足够展示业务流程；角色选择只是流程模拟，不是安全机制。 追问：如果用户一定要 Web 界面怎么办？——需要先征得同意、更新 `AGENTS.md` 范围，再引入相应技术；当前版本不包含。
**F2. 两个进程同时运行、同时借最后 1 本书，会发生什么？**
答：当前实现没有跨进程文件锁或版本号，两个进程启动时各自把 CSV 加载到内存，各自看到 `availableCopies = 1`，都通过借书校验，各自写 `.tmp`、备份并替换文件；后完成的进程会覆盖先完成的写入（丢失更新），可能造成超借或记录丢失。`ATOMIC_MOVE` 只保证单次文件替换不被看到半截，不保证多进程互斥；这是单进程、单用户控制台设计的已知局限。 追问：怎么修？——至少加单实例锁或文件锁；更完整的方案是数据库/事务或带版本号的乐观并发控制，并在保存前重新加载校验。
**F3. 这个系统的性能/规模怎么样？**
答：所有数据全量加载进内存，`findAll()` 每次复制并排序是 O(n log n)，`activeLoanCount` / `nextId` 扫描全部记录，保存时全量重写 CSV，CSV 解析是线性扫描；对课程规模（几百到几千条记录）完全够用。规模变大后需要索引、增量写入、分页、数据库或内存缓存；这是取舍，不是当前缺陷。 追问：为什么不一开始就建索引？——课程规模不需要，过早优化会增加复杂度；清晰的线性逻辑更容易验证正确性。
**F4. 如果再给你时间，下一步会改什么？**
答：优先级从高到低：先确保测试覆盖全部规范矩阵并实际运行（尤其是保存失败回滚、损坏 CSV、到期边界）；增加单实例/文件锁避免多进程覆盖；考虑崩溃恢复日志（跨多文件替换失败/中断）；优化查询与保存（索引、增量写）；再考虑需求范围内的扩展（如更多查询条件）必须同步更新规范。范围外功能（Web、数据库等）需要先征得同意。 追问：测试方面你最想补哪几类？——用 `@TempDir` 的持久化往返/损坏文件测试、可注入 `FileReplacer` 的替换失败回滚测试、`MutableClock` 驱动的逾期与罚款边界测试、脚本化 `ConsoleIO` 的端到端流程测试。
**F5. 为什么要注入 `Clock`？它怎么支持测试？**
答：业务时间必须可控制：`Main.main` 传 `Clock.systemDefaultZone()`，测试/`Main.run` 可传固定或可推进的时钟；`BorrowService`、`ReaderService`、`ConsoleApp` 都通过构造器拿 `Clock`，业务代码统一用 `LocalDateTime.now(clock)` / `LocalDate.now(clock)`，`BorrowRecord` 的派生方法接收 `today` 参数而不是内部调 `now()`。测试可以用 `MutableClock` 把时间设到借书日，再 `plusDays(30)` 验证到期日当天归还无罚款，再 `plusDays(1)` 验证逾期 1 天罚款 0.50，完全不依赖真实日期和 `Thread.sleep`。 追问：`Clock.fixed` 和 `MutableClock` 的区别？——`Clock.fixed` 时间不动，适合单次快照；`MutableClock`（项目测试支撑类，UTC 时区）可以 `set`/`plusDays`/`plusHours`，适合跨日期流程。
**F6. 如果老师把系统时间调到过去会怎样？**
答：借书用当前 `now` 算 `borrowedAt` 和 `dueDate`；归还时 `returnBookInternal` 检查 `returnAt.isBefore(existing.getBorrowedAt())` 就抛 `BusinessException("归还失败：当前时间早于借出时间，无法归还记录 ...")`；`BorrowRecord` 的构造器和 `markReturned` 也会检查归还时间不早于借出时间，加载 CSV 时同样拒绝时间倒流的已归还记录。如果只是把系统时间调早但仍在借出时间之后，逾期状态按新的当天日期实时派生；配置不回溯。 追问：借书时如果时钟倒退到比已有记录更早，会阻止借书吗？——当前 `borrowBook` 只校验规则，不比较其他记录时间；新记录的 `borrowedAt` 用当前时钟，`dueDate` 也随之计算，记录自身时间合法即可。
**F7. 为什么用 `List`/`Map` 而不是数组？**
答：`Map` 按 `bookId`/`readerId`/`recordId` 查找平均 O(1)，数组要线性查找且需要自己扩容；`List` 有丰富的集合操作（`copyOf`、排序、`contains` 等）并且接口解耦；项目内部用 `LinkedHashMap` + 排序后的列表返回，既查找方便又保证输出顺序。数组适合固定长度和高性能数值计算，这里不合适。 追问：`Map` 的键为什么用 `String` 编号而不是对象？——编号是主键，不可变、可序列化到 CSV，且实体 `equals` 默认是引用比较，不适合做键。
**F8. 为什么用异常而不是返回 `boolean`/错误码？**
答：业务失败需要携带具体的中文上下文（哪个读者、哪本书、上限多少、记录编号等），异常能把消息和 cause 一起向上传播，调用方可以在能处理的层（UI 子菜单）统一捕获，服务内部无需层层判断返回值；`Main` 还能在启动阶段区分退出码。返回 `boolean` 或错误码容易丢失原因、迫使每层写样板判断，且容易被忽略。 追问：异常会不会影响性能？——异常只用于真正的失败路径，不用作正常控制流，正常借还不会抛异常；开销可接受。
**F9. 你这个项目是不是照模板/AI 写的？怎么证明你理解？**
答：项目按课程规范和公开资料独立实现，过程中可能参考了文档和工具，但每个关键类我都能讲清职责、调用链、错误路径和边界；例如我能现场手写借书的六步校验、到期日边界公式、三阶段保存的失败回滚，也能解释为什么校验器要等三张表加载完再跑。建议准备一个你能现场修改的小需求，比如把默认借期改为 7 天，说明改 `config/library.properties` 或 `BusinessRules` 默认值，并指出 UI 提示里数字来自 `rules`。 追问：那你说说 `BorrowService.borrowBook` 的第三个校验是什么？——同一读者对同一图书不能有未归还记录，代码在 `allRecords` 循环里检查 `!isReturned && readerId && bookId`。
**F10. 如果需求改成“借期 7 天、上限 3 本、每天 1.00 元”，要改哪里？**
答：不需要改业务逻辑：`config/library.properties` 里把 `loan.period-days=7`、`borrow.max-active=3`、`fine.daily-rate=1.00` 即可（或改 `BusinessRules` 的默认常量），`BusinessRules` 会校验取值范围（7 在 1–365、3 在 1–100、1.00 非负且两位小数）；`BorrowService` 从 `rules` 读取上限、借期和费率，提示文案里的数字也来自 `rules`；新借阅用新借期，新归还按新费率，历史 `dueDate`/`overdueDays`/`fine` 不回溯。要同步更新 README/配置文档，并按新规则补测试。 追问：如果改成“上限 0 本”或“借期 0 天”呢？——`BusinessRules` 会抛 `ValidationException`，`ConfigLoader` 包成 `DataAccessException`，启动失败并给出范围提示，不会带着非法配置运行。
**F11. 如果借书成功但写文件失败，系统会告诉用户成功了吗？**
答：不会。`borrowBook` 在 `commitCoordinator.commit(...)` 成功返回之后才 `return record.copy()`；如果 `commit` 抛 `DataAccessException`，catch 块先 `restore` 两个内存快照再重新抛出，UI 捕获后显示 `[错误] 操作失败，数据未修改：...`。也就是说“提示借阅成功”和“文件已写入”是绑定的，不会出现提示成功但文件没保存的情况。 追问：`prepareWrite()` 本身抛异常（比如内存对象不合法）怎么算？——它在 `commit` 调用参数求值时位于 `try` 块内，同样被 catch 并恢复快照。
**F12. 为什么借书校验顺序是固定的？能调换吗？**
答：顺序影响用户在同时违反多条规则时看到哪条提示，需求明确规定顺序：读者有效 → 图书有效 → 无重复未归还 → 无逾期未还 → 未达上限 → 有库存；代码严格按这个顺序写，并且“逾期”先于“上限”，让用户先看到更根本的阻塞原因。不能随意调换，否则错误提示与规范/测试不一致；如果业务要求变，应先更新规范和测试再改代码。 追问：重复借阅和读者不存在同时发生时先报哪个？——先报读者不存在，因为第 1 步先检查读者。
**F13. 为什么管理员筛选“全部未归还”不支持？**
答：`BorrowStatus` 是三态互斥：`BORROWED`（未归还且 `today ≤ dueDate`）、`OVERDUE`（未归还且 `today > dueDate`）、`RETURNED`；管理员状态筛选只提供 0 全部、1 借阅中、2 逾期未还、3 已归还。要查看全部未归还，可以分别筛选“借阅中”和“逾期未还”，或查看“全部”；需求说明中也明确不支持“全部未归还”这个组合状态，避免引入第四个枚举值。 追问：读者端的“我的当前借阅”呢？——它直接调用 `listCurrentLoans`，会同时包含借阅中和逾期未还的记录（不按状态拆分）。
**F14. 如果 CSV 中 `fine` 写了三位小数，或者未归还记录有非零罚款，会发生什么？**
答：加载会失败并报 `DataAccessException`（带文件和行号）：`BorrowRecord` 构造器检查 `fine.scale() > 2` 抛 `ValidationException("罚款金额最多保留 2 位小数")`，未归还记录要求 `overdueDays == 0` 且 `fine` 数值为 0，否则分别报 `"未归还记录的逾期天数必须为 0"` / `"未归还记录的罚款金额必须为 0.00"`；这些校验在 `CsvBorrowRecordRepository.load` 里被包装成“数据文件 ... 第 N 行解析失败：...”。已归还记录的 `overdueDays` 必须与 `dueDate`/`returnedAt` 算出的天数一致，否则报 `"逾期天数与应还日期、归还日期不一致"`。 追问：为什么不对已归还记录的 `fine` 也校验公式？——配置费率可能已经改过，历史罚款按归还时的费率固化，不能用当前费率重算；只校验非负且最多两位小数。

---
## 6. 现场演示脚本（照着做即可）
> 在项目根目录 `D:\java_assignment` 执行；先确认 `mvn clean package` 已生成 `target/library-management-system.jar`。演示使用单独的数据目录（6.2 用空的 `data-smoke`，6.4 用 `data-overdue`），不要用默认 `data/`，也不要改仓库文件。
### 6.1 准备数据目录
```powershell
# 情况 A：使用 docs/demo-data（已提供）——先复制到 data-overdue，供 6.4 逾期演示；不要直接改原件
Copy-Item -Recurse docs\demo-data data-overdue
java -jar target/library-management-system.jar --data-dir data-overdue
# 情况 B：6.2 主冒烟流程从空目录 data-smoke 开始（步骤完全可控；目录不存在时首次保存会自动创建）
java -jar target/library-management-system.jar --data-dir data-smoke
```

`docs/demo-data/` 已提供（已核对内容，含中文、带逗号的书名、空邮箱、已删除图书/读者、已归还/未归还记录）：
- `books.csv`：B000001《Java核心技术 卷I》3 本可借 2；B000002《红楼梦》2 本可借 1；B000003《百年孤独》1 本可借 1；B000004《C语言程序设计：现代方法（第2版）》2 本可借 2；B000005 `"算法导论, 第3版"` 1 本可借 0，状态 `DELETED`（书名带逗号，CSV 里用双引号包裹）。
- `readers.csv`：R000001 张三（ACTIVE，邮箱 zhangsan@example.com）；R000002 李四（ACTIVE，邮箱空）；R000003 王五（DELETED）。
- `borrow-records.csv`：BR000001（B000001 / R000001，借 2026-11-20，应还 2026-12-20，未归还）；BR000002（B000002 / R000002，借 2026-12-25，应还 2027-01-24，未归还）；BR000003（B000003 / R000003，应还 2026-12-01，2026-12-03 归还，逾期 2 天，罚款 1.00）；BR000004（B000005 / R000001，应还 2026-10-01，2026-10-02 归还，逾期 1 天，罚款 0.50）。
- 库存等式核对：未归还记录只有 BR000001（B000001 3−1=2）、BR000002（B000002 2−1=1），其余在架图书可借=总数，已删除的 B000005 为 0。
### 6.2 主冒烟流程（逐项输入）
> `[回车]` 表示直接按 Enter；编号由程序生成，以成功提示为准。

**① 新增两本图书**：主菜单输入 `1`（管理员端）→ `1`（图书管理）→ `1`（新增图书）。
- 第一本：`ISBN（可选，直接回车跳过）:` 输入 `9787115428028`；`书名:` `Java面向对象程序设计`；`作者:` `张三`；`分类:` `计算机`；`馆藏总册数（1-9999）:` `2` → 预期 `[成功] 图书已新增，编号：B000001`。
- 仍在“图书管理”菜单再输入 `1`：`ISBN` 输入 `[回车]`（空 ISBN 合法，多本书可都不填）；`书名:` `数据结构`；`作者:` `李四`；`分类:` `计算机`；`馆藏总册数（1-9999）:` `1` → 预期 `[成功] 图书已新增，编号：B000002`。

**② 注册读者**：`0`（返回管理员端）→ `2`（读者管理）→ `1`（注册读者）；`姓名:` `王小明`；`电话:` `13800138000`；`邮箱（可选，直接回车跳过）:` `wang@example.com` → 预期 `[成功] 读者已注册，编号：R000001，注册日期：<今天>`。

**③ 管理员办理借书**：`0`（返回管理员端）→ `3`（借阅管理）→ `1`（办理借书）；`请输入读者编号:` `R000001`；`请输入图书编号:` `B000001` → 预期 `[成功] 借阅成功！记录编号：BR000001，借出时间：<当前时间>，应还日期：<借出日期 + 30 天>`（例如 2026-12-29 借出，应还为 2027-01-28）。

**④ 重复借阅失败**（仍在“借阅管理”）：再输入 `1` → `R000001` → `B000001` → 预期 `[错误] 借阅失败：读者 R000001 已借阅《Java面向对象程序设计》（B000001）且尚未归还`。

**⑤ 查询借阅记录**：输入 `3`（借阅记录查询）→ 读者编号 `[回车]` → 图书编号 `[回车]` → `状态筛选（0 全部，1 借阅中，2 逾期未还，3 已归还）:` `0` → 输出表格；BR000001 状态为 `借阅中`、归还时间 `-`、逾期天数 `0`、罚款 `-`。

**⑥ 有未归还不能删图书 + 取消删除**：`0`（返回管理员端）→ `1`（图书管理）→ `5`（删除图书）→ `B000001` → 确认 `y` → 预期 `[错误] 删除失败：图书 B000001《Java面向对象程序设计》仍有 1 本未归还，不能删除`。仍在“图书管理”，`5` → `B000002` → 确认时输入 `n` 或直接回车 → 预期 `已取消。`（B000002 仍在）。

**⑦ 读者端**：`0`（返回管理员端）→ `0`（返回主菜单）→ `2`（读者端）→ `请输入读者编号（输入 0 返回主菜单）:` `R000001` → 预期 `欢迎，王小明（R000001）！`。
- `1`（查询/浏览图书）→ 关键词 `[回车]` → 分类 `[回车]` → `只看有可借库存的图书？(y/N):` `n`：显示图书表（B000001 可借 1，B000002 可借 1）。
- `2`（借书）→ `请输入要借阅的图书编号:` `B000002` → 预期 `[成功] 借阅成功！记录编号：BR000002，...`。
- `4`（我的当前借阅）：显示 BR000001、BR000002，状态均为 `借阅中`。
- `3`（还书）：显示当前借阅表 → `请输入要归还的记录编号（输入 0 取消）:` `BR000001` → 预期 `[成功] 归还成功！记录编号：BR000001，归还时间：<当前时间>，逾期天数：0，罚款：0.00 元`。
- `5`（我的历史记录）：BR000001（`已归还`，罚款 `0.00`）和 BR000002（`借阅中`，罚款 `-`）。

**⑧ 管理员办理还书**：`0`（返回主菜单）→ `1`（管理员端）→ `3`（借阅管理）→ `2`（办理还书）→ `请输入借阅记录编号:` `BR000002` → 预期 `[成功] 归还成功！记录编号：BR000002，...，逾期天数：0，罚款：0.00 元`；此时两本书可借册数恢复为 2 和 1。

**⑨ 退出并验证重启恢复**：`0` → `0` → `0`（退出）→ 预期 `感谢使用，再见。`；再用 `java -jar target/library-management-system.jar --data-dir data-smoke` 启动并检查：`1 → 1 → 2` 图书列表（B000001/B000002 在，可借 2/1）；`0 → 2 → 2` 读者列表（R000001 在）；`0 → 3 → 3` 借阅记录查询（BR000001、BR000002 均为 `已归还`，归还时间与罚款 `0.00` 保留）；`0 → 0 → 2` 读者端 `R000001` → `4`（`你当前没有未归还的图书。`）、`5`（两条已归还历史）；最后 `0 → 0 → 0` 退出。

> 可选第 ⑩ 步（验证逻辑删除 + 重启）：重启验证完成后，管理员端 `1 → 1 → 5`（删除图书）输入 `B000002` → 确认 `y` → 预期 `[成功] 图书 B000002 已删除（历史借阅记录仍保留）。`；退出再重启，`图书列表` 不再显示 B000002，但读者端 `R000001` 的 `5 我的历史记录` 仍能显示书名 `数据结构`。删除成功后重启可以通过校验（见 4.6 第 4 步）。
### 6.3 演示借阅上限（可选，需要 6 本不同的书）
1. 用新数据目录启动（如 `data-limit`）。
2. 管理员端 `1 → 1`（新增图书）重复 6 次：书名依次 `T1`~`T6`，作者/分类随意，`馆藏总册数` 都填 `1`，ISBN 都回车 → 得到 B000001~B000006。
3. `0 → 2 → 1` 注册读者：姓名 `测试读者`，电话 `13800138000`，邮箱回车 → R000001。
4. `0 → 3 → 1` 依次借 R000001 与 B000001~B000005（5 次，均成功）；第 6 次借 B000006 → 预期 `[错误] 借阅失败：读者 R000001 当前未归还 5 本，已达到借阅上限 5 本`。
> 若期间有记录逾期，后续借书会先报“存在逾期未还记录”；演示当天操作不会跨期。
### 6.4 演示逾期与罚款（三种方式，按现场条件选）
**方式 A：使用 `docs/demo-data/`（目录已提供，推荐）**
1. `Copy-Item -Recurse docs\demo-data data-overdue`；用 `--data-dir data-overdue` 启动（该目录含已删除图书 B000005 与已删除读者 R000003，也验证逻辑删除后加载通过）。
2. 管理员端 `3 → 3`（借阅记录查询）→ 状态筛选 `2`（逾期未还）：以 2026-12-29 为例，BR000001（应还 2026-12-20）显示 `逾期未还`、逾期 9 天；2027-01-24 之后 BR000002 也会变为逾期未还（逾期天数按实际当天日期实时变化）。状态筛选 `3`（已归还）可看到 BR000003（逾期 2 天 / 1.00 元）和 BR000004（逾期 1 天 / 0.50 元），以及已删除读者「王五」和已删除图书「算法导论, 第3版」的名称仍能正常显示。
3. 管理员端 `3 → 1`（办理借书）→ 输入 `R000001` 和可借图书 `B000004` → 预期 `[错误] 借阅失败：读者 R000001 存在逾期未还记录（BR000001，图书 B000001），请先归还后再借阅`（若答辩日期已过 2027-01-24，R000002 也会被 BR000002 阻塞，可改用 R000002 演示）。
4. 管理员端 `3 → 2`（办理还书）→ 输入 `BR000001` → 预期显示 `逾期天数：N，罚款：X.XX 元`：`N = 今天 − 2026-12-20` 的天数（2026-12-29 当天 N=9，罚款 4.50 元），`X.XX = 0.50 × N`（默认费率）；再查状态 `3`（已归还）并重启，确认 `归还时间`、`逾期天数`、`罚款` 固化不变。还清后可再试 `3 → 1` 为 R000001 借 B000004，此时不再报逾期。

**方式 B：手工修改复制目录中的未归还记录（没有 demo-data 时）**
1. 先用 6.2 借出一本书（如 BR000001，`returned_at` 为空），退出程序；复制数据目录为 `data-overdue`。
2. 编辑 `data-overdue\borrow-records.csv` 中 `returned_at` 为空的那行（UTF-8 无 BOM、LF）：保持 `returned_at` 空、`overdue_days` 为 `0`、`fine` 为 `0.00`；把 `borrowed_at` 改成早于 `due_date` 的时间，把 `due_date` 改成“昨天”（例如今天 2026-06-10，可设 `borrowed_at=2026-05-01T09:00:00`、`due_date=2026-06-09`）；不要改 `books.csv` 的 `available_copies`（未归还记录数未变，库存等式仍成立）。
3. 用 `--data-dir data-overdue` 启动：查询记录应为 `逾期未还`，逾期天数为 1（以实际日期为准）；试借另一本被“存在逾期未还记录”拒绝；办理还书 → `逾期天数 = 今天 − due_date`，`罚款 = 0.50 × 天数`；重启后该项固化不变。
> 只能改复制出来的目录且必须先退出程序；改完必须满足表头和全部一致性约束，否则启动报 `[启动失败]`。

**方式 C：用固定时钟的测试（测试类已齐全，推荐用来理解边界）**
- 测试支撑类在 `src/test/java/com/library/support/`：`MutableClock`（UTC，可按 ISO 本地日期时间初始化并 `set` / `plusDays` / `plusHours`）；`TestFixture` 用同一数据目录组装真实仓储、服务、`CsvFileTransaction` 和 `MutableClock`，`reload` 模拟重启。
- 用例思路：时钟设 `2026-01-01T09:00:00` 借书，断言 `dueDate = 2026-01-31`；`plusDays(30)` 后还书断言 `overdueDays = 0`、`fine = 0.00`；`plusDays(31)` 后还另一条断言 `overdueDays = 1`、`fine = 0.50`。单类运行 `mvn -Dtest=<测试类名> test`。
- 仓库已有对应测试类（如 `BorrowServiceTest`、`CsvFileTransactionTest`、`EndToEndTest` 等）；2026-12-29 实际执行 `mvn clean test` 为 141 个测试全部通过，答辩前请自己再运行一次，不要在答辩中声称未运行的结果。
### 6.5 演示失败与稳定性场景
| 场景 | 操作 | 预期 |
|---|---|---|
| 非法菜单输入 | 主菜单输入 `abc` 或 `9` | `输入无效，请输入 0 到 2 之间的整数。`，重新提示 |
| 必填项为空 | 新增图书到 `书名:` 直接回车 | `输入不能为空，请重新输入。` |
| 非法整数 | `馆藏总册数（1-9999）:` 输入 `0` 或 `abc` | `输入无效，请输入 1 到 9999 之间的整数。` |
| 重复借阅/删除受限/取消删除 | 见 6.2 第 ④、⑥ 步 | 见上文对应提示；取消打印 `已取消。` |
| 不存在的读者/图书 | 办理借书输入 `R999999` / `B999999` | `[错误] 借阅失败：读者不存在：R999999` / `图书不存在：B999999` |
| EOF 正常退出 | 主菜单按 `Ctrl+Z` 再回车；或 `Get-Content inputs.txt \| java -jar target/library-management-system.jar --data-dir data-smoke` | 打印空行 + `输入已结束，系统退出。`，退出码 0（PowerShell 看 `$LASTEXITCODE`，cmd 看 `%ERRORLEVEL%`） |
| 参数错误 | `java -jar target/library-management-system.jar --data-dir`（缺目录） | `[参数错误] 不支持的命令行参数：[--data-dir]` + 用法，退出码 2 |
| 数据文件损坏 | 复制 `data-smoke` 为 `data-bad`，改坏 `books.csv` 第一行表头的一个字段，启动 `--data-dir data-bad` | `[启动失败] 数据文件表头不匹配：... 第 1 行，期望 ...，实际 ...`，退出码 1，不进菜单 |
| 保存失败 | 复制 `data-smoke` 为 `data-fail`，退出后在 `data-fail` 下新建**文件夹** `books.csv.tmp`；启动后新增图书 | `[错误] 操作失败，数据未修改：保存数据失败，数据未修改：...`；图书列表没有新书；删除该文件夹后恢复 |

> 也可用“数据目录不可写”演示保存失败，但 Windows 权限表现因机器而异；把 `books.csv.tmp` 建成文件夹更稳定。普通失败一般看不到 `.bak` 残留，它只在替换阶段回滚时使用。
> 另可用 `docs/demo-data` 演示：带逗号书名 `"算法导论, 第3版"` 的 CSV 引号转义、已删除图书/读者仍在历史记录中显示名称、以及空邮箱 R000002 的显示（`-`）。
### 6.6 演示解说词（边做边说）
- 打开：“启动先读配置和三个 CSV，并做一次跨文件校验。”
- 新增后：“每新增一条就立即重写 `books.csv`，不是退出才保存。”
- 借书后：“借书同时改了库存和借阅记录两个文件，作为一个保存单元提交。”
- 还书后：“到期日当天还罚 0，逾期才按每天 0.50 计算，归还时固化。”
- 重启后：“数据还在，说明加载—保存闭环是通的。”
- 失败时：“输入错误只提示不退出；业务错误转中文提示；文件错误提示‘操作失败，数据未修改’。”

---
## 7. 四轮复习计划与答辩边界
### 7.1 四轮学习法

**第 1 轮：架构与流程（约 1–2 小时）**
- 读 `AGENTS.md` 的 1–7 节 + 本指南第 1、2 节 + [设计文档](design.md)（如果已存在）；在纸上画分层图 `ui → service → repository → model`，标出 `Main` 的组装顺序。
- 不看书，用自己的话讲清两条链路：
  - 借书：主菜单 `1 → 3 → 1` → `AdminMenu.borrowBook` → `BorrowService.borrowBook` → 六步校验 → 生成记录/扣库存 → `prepareWrite` × 2 → `CsvFileTransaction.commit` → 写 `books.csv` 和 `borrow-records.csv`。
  - 还书：主菜单 `2 → 3`（读者端）→ `ReaderMenu.returnBook` → `returnBookForReader` → `returnBookInternal` → `markReturned` 算天数/罚款 → `returnCopy` → commit → 重启后记录固化。
- 自检：能说出五个关键设计点（1.2 节）吗？能解释为什么借书要两个文件一起保存吗？

**第 2 轮：核心源码（约 2–3 小时）**
- 按依赖顺序读，每类记三句话（职责、依赖、被谁调用）：① `model/Book.java`、`Reader.java`、`BorrowRecord.java`、三个状态枚举、两个查询条件 record；② `config/BusinessRules.java`、`ConfigLoader.java`、`util/ValidationUtils.java`、`IdGenerator.java`；③ `repository/CsvUtils.java` → `CsvBookRepository.java`（再扫另两个仓储）→ `FileCommitCoordinator.java`、`CsvFileTransaction.java`；④ `service/LibraryIntegrityValidator.java` → `BookService.java` → `ReaderService.java` → `BorrowService.java`；⑤ `ui/ConsoleIO.java`、`StreamConsoleIO.java`、`InputReader.java`、`ConsoleApp.java`、`AdminMenu.java`、`ReaderMenu.java`、`ViewFormatter.java`；⑥ 最后读 `Main.java` 串起组装关系。
- 在每个关键方法旁标出：校验顺序、公式、异常消息、快照/提交点。
- 自检：不看代码说出 `borrowBook` 六步校验、`returnBookInternal` 的检查顺序、`CsvFileTransaction` 三阶段与失败回滚。

**第 3 轮：动手运行（约 1–2 小时）**
- 从干净状态执行 `mvn clean package`（失败时先解决或如实记录，不要跳过）。
- 照第 6 节走一遍主流程，每步打开 `data-smoke` 下的 CSV 对照：新增图书后看 `books.csv` 一行；借书后看 `available_copies` 从 2 变 1、`borrow-records.csv` 新增一行（`returned_at` 空、`overdue_days` 0、`fine` 0.00）；还书后看 `returned_at`、`overdue_days`、`fine` 写入；重启再看列表。
- 至少观察：非法输入重试、重复借阅、删除有未归还的书、取消删除、EOF、损坏表头启动失败、`books.csv.tmp` 文件夹导致的保存失败。
- 有余力按 6.4 演示逾期（仓库已有 `docs/demo-data`，用方式 A；也可了解方式 B/C）。
- 自检：不看指南独立完成 6.2 的菜单操作并解释每个提示。

**第 4 轮：自测问答与模拟答辩（约 1–2 小时）**
- 用第 5 节自测：先只看问题口述 2–4 句答案，再对照；重点练 A2、B1、C4、C5、C9、D1、D6、D7、E7、E9、F2、F11。
- 找同学随机抽 10 题并追问“为什么/如果……呢”；练 30 秒和 2 分钟讲解稿各 3 遍并计时。
- 答辩前一晚：实际运行 `mvn clean test` 与 `mvn clean package`，走一遍 6.2 冒烟流程；确认 JAR、演示数据目录与 `docs/demo-data/` 位置；不要在答辩前改代码。
### 7.2 “必须能独立讲清” vs “可以坦诚说明未深入”
**必须能独立讲清（能直接回答并举出代码位置）：**
- 分层与依赖方向、`Main` 组装顺序、构造器注入的意义；
- 借书六步校验顺序与每条具体错误；借阅状态三态派生、到期日当天边界、逾期公式与 `HALF_UP` 舍入；
- `dueDate` 借出时确定、`overdueDays`/`fine` 归还时固化、配置变更不回溯（上限借书时校验、借期只影响新借阅、罚款按归还时费率）；
- 逻辑删除及删除约束、修改馆藏总数规则、同一读者同一图书不重复未归还；
- 字段校验规则（ID、ISBN 唯一、电话/邮箱、日期）、三个 CSV 文件名与表头、可空字段、RFC 4180 转义、缺失/空/仅表头语义；
- 启动校验顺序与跨文件不变量、损坏数据报错、退出码 0/1/2；
- `CsvFileTransaction` 三阶段、`.tmp`/`.bak`、`ATOMIC_MOVE` 回退、逆序回滚、多文件保存单元；
- `snapshot`/`restore` 与 `FileCommitCoordinator` 配合、失败时为什么“数据未修改”；
- `ConsoleIO`/`InputReader` 行读取、非法输入重试、y/N 确认、EOF 正常退出；管理员/读者端菜单路径；
- `Clock` 注入如何支持测试；当前是单进程、无跨进程并发控制的后果。

**可以坦诚说明“没有深入”，但要给出边界与设计层面的回答：**
- JVM 内部（类加载、JIT、GC 算法与调优、内存模型）：“课程项目没有深入 JVM 内部，只依赖标准 GC 和 try-with-resources 管理资源。”
- `ATOMIC_MOVE` 在具体文件系统上的实现、掉电持久性（fsync/目录同步）：“用 NIO 标准 API 并在不支持时回退；没有额外磁盘刷写和崩溃日志，这是已知边界。”
- 并发与事务隔离：“没有数据库事务和跨进程锁；单进程靠快照和保存单元回滚；多进程会丢更新，属于范围外限制。”
- 性能基准与调优：“课程规模用全量加载和线性扫描，没有做性能基准测试。”
- JUnit/Maven 插件内部机制、覆盖率数字：只说你实际运行过的命令和结果，不编造数字或测试类名。
- 高级 Java 特性（反射、注解处理器、模块系统、虚拟线程等）：“项目只用到基础类/接口、record、switch 表达式、lambda、try-with-resources，没有使用这些特性。”
### 7.3 遇到不会的问题怎么办
1. **先诚实承认**：“这个问题我没有专门深入/我需要想一下”，不要硬编。
2. **把问题拉回设计推理**：例如“多进程同时借最后一本”——两个进程各自加载内存、没有跨进程锁、后写覆盖先写、可能超借；可加单实例锁/数据库事务/乐观锁。
3. **区分“代码事实”与“我的建议”**：说清“当前代码是这样……；如果要支持……，需要改……”。
4. **回到可验证范围**：“这一点我可以现场从代码确认”，然后打开源码或运行；不要假装运行过。
5. **不辩解、不夸大**：承认“范围外/已知限制”比编造功能更能体现工程判断；老师通常追问你是否理解取舍，而不是背 API。

---
## 8. 术语表（中文 + English + 一句话解释）
| 中文 | English | 一句话解释 |
|---|---|---|
| JDK | Java Development Kit | Java 开发工具包（编译器 `javac`、运行环境、工具）；本项目用 JDK 17 |
| JRE | Java Runtime Environment | JVM + 标准类库，能运行 Java 程序 |
| JVM | Java Virtual Machine | Java 虚拟机，执行 `.class` 字节码并管理内存 |
| Maven | Apache Maven | Java 构建与依赖管理工具；本项目用 `pom.xml` 管理编译、测试、打包 |
| JAR | Java Archive | 含 `.class` 与 `MANIFEST.MF` 的 zip 包，`java -jar` 可运行 |
| 包 | package | 命名空间与目录组织方式，如 `com.library.service` |
| 类 | class | 字段 + 构造器 + 方法的定义；Java 类默认是引用类型 |
| 接口 | interface | 声明行为契约的类型，用 `implements` 实现；如 `BookRepository`、`ConsoleIO` |
| 枚举 | enum | Java 枚举是类，可有字段和方法；如 `BorrowStatus` 带中文显示名 |
| 记录 | record | Java 16+ 不可变数据载体，自动生成构造器/访问器/`equals`；如 `BusinessRules` |
| POJO / 领域模型 | POJO / domain model | 封装数据与行为的领域对象；如 `Book`、`Reader`、`BorrowRecord` |
| 封装 | encapsulation | 隐藏字段、只能通过方法改状态；如 `availableCopies` 无 setter |
| 继承 | inheritance | 子类复用父类类型/实现；本项目主要用于异常体系和 `MutableClock` |
| 多态 | polymorphism | 接口引用在运行时指向不同实现；如 `FileCommitCoordinator` → `CsvFileTransaction` |
| 组合优于继承 | composition over inheritance | 通过持有并委托对象复用能力；如 Service 注入仓储、时钟 |
| 仓储 | Repository | 负责实体集合与持久化映射的抽象；本项目三个接口 + CSV 实现 |
| 服务 | Service | 负责业务规则、跨实体流程和持久化编排；本项目三个 Service |
| 依赖注入 | Dependency Injection (DI) | 依赖由外部传入而非内部 `new`；本项目全部构造器注入，`Main` 组装 |
| 依赖倒置 | dependency inversion | 高层依赖接口而非具体实现；如服务依赖 `FileCommitCoordinator` 而非 `CsvFileTransaction` |
| 静态 | static | 属于类而非实例的成员；如 `ValidationUtils` 的静态方法、`Main.main` |
| 常量 | `static final` | 类级别不可变值；如 `DEFAULT_MAX_ACTIVE_LOANS` |
| 访问器 | getter / accessor | 读取字段的方法；如 `getTitle()`，record 用 `title()` |
| 可选值 | Optional | 可能缺失的返回值容器；如 `findById` 返回 `Optional<Book>` |
| 列表 | List / ArrayList | 有序可变序列；项目用 `ArrayList` 收集、`List.copyOf` 返回不可变副本 |
| 映射 | Map / HashMap | 键值映射，键唯一；`HashMap` 不保证顺序，用于临时索引 |
| 链式哈希映射 | LinkedHashMap | 保留插入顺序的 `Map`；仓储内部按 ID 保存实体 |
| 大十进制数 | BigDecimal | 精确十进制数，用于金额和舍入；避免 `double` 误差 |
| 舍入模式 | RoundingMode | `BigDecimal` 的舍入规则：`HALF_UP` 四舍五入、`UNNECESSARY` 禁止舍入 |
| 本地日期 / 日期时间 | LocalDate / LocalDateTime | 不可变日期 / 日期时间；如 `dueDate`、`borrowedAt`（截断到秒） |
| 时钟 | Clock | 时间来源抽象；生产用 `Clock.systemDefaultZone()`，测试可注入固定/可推进时钟 |
| 时间差 | ChronoUnit | `java.time` 的时间单位；`ChronoUnit.DAYS.between(...)` 算天数 |
| 日期格式化器 | DateTimeFormatter | 格式/解析器；CSV 用严格 `yyyy-MM-dd'T'HH:mm:ss` |
| 受控异常 | controlled exception | 项目自定义 `LibraryException` 及其三个子类 |
| 受检 / 非受检异常 | checked / unchecked exception | 编译器是否强制处理；本项目全部 unchecked（继承 `RuntimeException`） |
| 异常链 / 抑制异常 | cause / suppressed | 包装底层异常保留 `cause`；回滚失败用 `addSuppressed` 附加 |
| try-with-resources | try-with-resources | 自动关闭资源的语法（类比 C# `using`）；用于读取配置文件 |
| 垃圾回收 | Garbage Collection (GC) | JVM 自动回收不可达对象；没有确定性析构函数 |
| 函数式接口 / lambda | functional interface / lambda | 单抽象方法接口可用 lambda/方法引用实现；如 `FileReplacer` |
| switch 表达式 | switch expression | `switch` 可返回值并用 `->` 分支；如状态筛选映射 |
| JUnit | JUnit 5 (Jupiter) | Java 单元测试框架；`junit-jupiter` 5.11.4 仅 `test` 作用域 |
| 夹具 | fixture | 测试环境/数据组装；项目 `TestFixture`、`MutableClock` |
| CSV | Comma-Separated Values | 逗号分隔文本格式；本项目三个数据文件 |
| RFC 4180 | RFC 4180 | CSV 公开规范：双引号包裹字段，内部 `"` 写成 `""` |
| BOM | Byte Order Mark | 文件开头字节序标记；项目要求 UTF-8 无 BOM、LF 换行 |
| 原子替换 | atomic move | `Files.move(..., ATOMIC_MOVE, REPLACE_EXISTING)`；不支持时回退普通替换 |
| 临时 / 备份文件 | `.tmp` / `.bak` | 提交前写的同目录临时文件、替换前的原文件备份；成功/回滚后清理 |
| 回滚 | rollback | 失败时恢复操作前状态；分磁盘回滚（`CsvFileTransaction.rollback`）和内存回滚（`restore`） |
| 快照 | snapshot | 操作前保存的完整副本；仓储 `snapshot()` 返回全部对象副本 |
| 保存单元 | save unit | 一次业务涉及的全部文件作为一个整体提交；如借书的图书 + 记录 |
| 逻辑删除 | soft delete | 不删行，只把状态改为 `DELETED` 保留历史引用 |
| 派生状态 | derived status | 由其他字段实时算出的状态；`BorrowStatus` 由 `returnedAt`/`dueDate`/当天日期派生 |
| 不变量 | invariant | 必须始终成立的约束；如 `ACTIVE` 图书 `availableCopies = totalCopies − 未归还数` |
| 一致性校验 | integrity validation | 启动时检查行级与跨文件不变量；`LibraryIntegrityValidator` |
| 单进程 | single process | 同一时间只有一个程序实例访问数据目录；本项目未实现跨进程锁 |
