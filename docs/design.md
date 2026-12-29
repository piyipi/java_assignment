# 图书馆管理系统设计文档

## 1. 文档说明

### 1.1 文档信息

| 项目 | 内容 |
|---|---|
| 文档名称 | 《图书馆管理系统设计文档》 |
| 文档版本 | v1.1 |
| 对应代码基线 | `pom.xml` 坐标 `com.library:library-management-system:1.0.0`，Java 17；主代码 39 个 Java 文件（`src/main/java/com/library`）；测试代码 20 个 Java 文件（18 个测试类 + 2 个测试夹具）；默认配置 `config/library.properties` |
| 配套交付物 | `README.md`、`docs/design.md`（本文件）、`docs/defense-guide.md`、`docs/demo-data/`（5 本图书、3 位读者、4 条借阅记录） |
| 编写依据 | 课程设计 PDF 第 1 题“图书馆管理系统”；仓库规范 `AGENTS.md`；当前仓库主代码、测试与 README |
| 文档状态 | 与最终实现一致。2026-12-29 验证：`mvn clean test` 运行 141 个测试，失败 0、错误 0、跳过 0；`mvn clean package` 构建成功并生成 `target/library-management-system.jar`；使用演示数据副本启动 JAR 成功 |
| 冲突处理约定 | 若后续代码与 `AGENTS.md` 不一致，本文档以代码实际行为为准，并在第 12.1 节记录已知差异 |

### 1.2 阅读指南

| 读者 | 建议阅读顺序 | 说明 |
|---|---|---|
| 零 Java 基础的 C++/C# 同学 | 第 3 章 → 第 2、4、5、6 章 → 第 8、10 章 | 第 3 章用类比方式补齐 Java 基础；第 10.4 节用一次“新增图书”请求串起全部分层 |
| 课程指导教师 | 第 2、4、5、6、7、9、12 章 | 重点核对需求覆盖、分层与 OOP、业务规则、持久化正确性、设计取舍和追踪表 |
| 维护者 / 答辩准备 | 第 4–11 章，重点第 12.2 节追踪表 | 每一条追踪行都可以在代码与文档中找到对应位置；面向 C++/C# 背景同学的自学与答辩速记另见配套的 `docs/defense-guide.md` |

### 1.3 术语约定

- 本文档中的“规范”指 `AGENTS.md`；“代码”指 `src/main/java/com/library` 下的当前实现。
- 代码标识符、类名、方法名、文件名、CSV 表头保持英文原样，其余叙述使用中文。
- “在架 / 正常”分别对应 `BookStatus.ACTIVE`、`ReaderStatus.ACTIVE`；“逻辑删除”对应状态置为 `DELETED`。

---

## 2. 项目概述与需求分析

### 2.1 背景与目标

本项目是《面向对象程序设计（JAVA）》课程设计第 1 题“图书馆管理系统”（难度 ★★★★★）。系统以单机、单进程、中文控制台菜单的形式运行，模拟管理员与读者之间的图书检索、借阅、归还、逾期处理与库存维护，并把全部业务数据持久化到 UTF-8 CSV 文件，做到程序重启后数据不丢失、非法输入不崩溃、保存失败不留下“内存成功、磁盘失败”的不一致状态。

核心设计目标：

1. **规则正确**：借阅上限、逾期停借、到期日边界、罚款计算、删除约束均集中在一处可验证的实现中。
2. **数据可靠**：每次写操作立即落盘；多文件写操作作为一个保存单元提交，失败时内存与磁盘一起回滚。
3. **结构清晰**：严格分层，构造器注入依赖，业务时间通过 `Clock` 注入，UI 未绑定标准输入输出。
4. **教学适配**：在满足课程要求的前提下，不引入任何第三方运行时依赖，便于阅读、答辩与复现。

### 2.2 角色与使用场景

| 角色 | 进入方式 | 常用场景 |
|---|---|---|
| 管理员 | 主菜单选 `1. 管理员端` | 维护图书与读者资料、办理借书/还书、按条件查询借阅记录 |
| 读者 | 主菜单选 `2. 读者端`，输入本人读者编号 | 查询图书、借书、归还本人图书、查看本人当前借阅与历史记录 |

读者端可执行的操作全部由 `BorrowService` 校验（如 `returnBookForReader` 拒绝归还他人记录）。角色选择不是安全边界，不存在密码或登录认证，仅用于流程模拟。

### 2.3 功能需求

| 编号 | 模块 | 功能需求 | 实现要点 |
|---|---|---|---|
| FR-01 | 图书管理 | 新增图书 | 校验字段、规范化 ISBN、全库（含已删除）ISBN 唯一、生成 `B`+6 位编号、可借册数=总册数、立即写 `books.csv` |
| FR-02 | 图书管理 | 图书列表与组合查询 | 仅返回 `ACTIVE` 图书；关键词匹配书名/作者/ISBN/分类；分类精确匹配；可只看有库存；按 `bookId` 升序 |
| FR-03 | 图书管理 | 修改图书 | 仅 `ACTIVE` 可改；可改 ISBN、书名、作者、分类、馆藏总册数；总册数不得低于未归还数；可借册数=总册数−未归还数 |
| FR-04 | 图书管理 | 逻辑删除图书 | 删除前二次确认；存在未归还记录时拒绝；成功后 `status=DELETED`、`availableCopies=0`，保留历史 |
| FR-05 | 读者管理 | 注册读者 | 校验姓名、电话、可选邮箱；生成 `R`+6 位编号；注册日期取注入时钟；初始 `ACTIVE` |
| FR-06 | 读者管理 | 读者列表与关键词查询 | 仅返回 `ACTIVE` 读者；关键词匹配编号/姓名/电话；按 `readerId` 升序 |
| FR-07 | 读者管理 | 修改读者 | 仅 `ACTIVE` 可改；修改姓名、电话、邮箱；支持“保持不变”和“显式清空邮箱” |
| FR-08 | 读者管理 | 逻辑删除读者 | 删除前二次确认；存在未归还记录时拒绝；历史记录保留 |
| FR-09 | 借阅管理 | 借书 | 管理员代办或读者为本人办理；六步校验；生成 `BR`+6 位记录；库存减一；同时持久化 `books.csv` 与 `borrow-records.csv` |
| FR-10 | 借阅管理 | 还书 | 管理员按记录编号办理；读者仅可归还本人记录；计算并固化逾期天数与罚款；库存加一 |
| FR-11 | 借阅管理 | 读者端自助 | 输入读者编号验证 `ACTIVE` 后，可查询图书、借书、还书、查看当前借阅与历史记录 |
| FR-12 | 借阅管理 | 借阅记录查询 | 管理员按读者、图书、派生状态组合筛选；读者仅查看本人；结果按 `recordId` 升序 |
| FR-13 | 配置 | 业务规则加载 | 无配置文件用默认值；存在时逐项覆盖；未知键、非法值导致启动失败 |
| FR-14 | 持久化 | 自动加载与保存 | 启动加载三张 CSV 并做行级与跨表校验；每次写操作立即保存；失败回滚 |
| FR-15 | 交互 | 中文控制台与容错 | 按行解析输入、非法输入重试、删除确认、EOF 正常退出、中文错误提示不泄露堆栈 |

### 2.4 非功能需求

| 编号 | 类别 | 非功能需求 | 设计响应 |
|---|---|---|---|
| NFR-01 | 一致性 | 成功操作必须已落盘；失败操作内存与磁盘都保持操作前状态 | 仓储仅在内存改副本；`FileCommitCoordinator` 保存单元 + 服务层快照恢复 |
| NFR-02 | 稳定性 | 任意菜单输入、编号、数字、文件损坏、I/O 失败都不能让程序向用户抛堆栈或静默丢数据 | 受控异常体系、UI 捕获、启动校验、退出码 `0/1/2` |
| NFR-03 | 可测试性 | 测试可脱离真实日期、真实 `data/` 目录与真实控制台 | 注入 `Clock`、`ConsoleIO`、`Path`；`CsvFileTransaction` 可注入 `FileReplacer` 模拟替换失败 |
| NFR-04 | 可维护性 | 分层明确、依赖单向、公共 API 有 Javadoc、命名统一 | `ui → service → repository → model`；构造器注入；无静态可变全局状态 |
| NFR-05 | 依赖约束 | 运行时零第三方库，仅测试使用 JUnit 5 | `pom.xml` 中唯一依赖为 `junit-jupiter`（`test` 作用域）；CSV、校验、时间、金额全部用 JDK |
| NFR-06 | 性能与容量 | 单机单用户规模下响应即时；ID 上限 6 位不溢出 | `LinkedHashMap` 按 ID 查找 `O(1)`；查询线性扫描；整文件重写在课程规模下可接受（见 9.8） |
| NFR-07 | 可移植与编码 | JDK 17、UTF-8、可执行 JAR，Windows/Linux 均可运行 | Maven `--release 17`，`maven-jar-plugin` 指定 `mainClass=com.library.Main` |
| NFR-08 | 文档与追踪 | README、设计文档、配置说明、演示数据、需求追踪表与代码一致 | `README.md`（编译/运行/菜单/配置/数据/演示/测试/限制/FAQ）、`docs/design.md`（本文件）、`docs/defense-guide.md`、`docs/demo-data/`、配置注释；追踪表见第 12.2 节 |

### 2.5 范围界定

**范围内**：图书新增/修改/逻辑删除/组合查询；读者注册/修改/逻辑删除/关键词查询；借书、还书、逾期识别、逾期天数与罚款计算、库存同步；借阅记录查询（管理员全部记录筛选、读者本人当前与历史）；业务规则配置加载；三张 CSV 的加载、校验、保存与回滚；中英文混合表头的中文控制台交互；设计文档与源代码注释。

**范围外**（未实现，且不宣称支持）：数据库、Spring/Quarkus 等框架、Web/Swing/JavaFX 界面；登录密码、会话、加密、权限认证；图书预约、续借、罚款支付/退款、信用分；多用户并发访问、网络服务、REST API；多模块工程、微服务、消息队列、缓存中间件；CSV 之外的导入导出格式。

### 2.6 验收标准

1. 范围内的需求（FR-01 至 FR-15）均有可运行实现，且不包含范围外功能。
2. 借还书、逾期边界、库存等式、删除约束、配置加载、损坏文件、保存失败回滚均有对应自动化测试；2026-12-29 最终基线执行 `mvn clean test` 通过（141 个测试，0 失败、0 错误、0 跳过）。
3. `mvn clean package` 构建成功并生成 `target/library-management-system.jar`；以 `docs/demo-data/` 的副本启动 JAR 冒烟成功，按第 11 章命令可走通“新增图书 → 注册读者 → 借书 → 还书 → 退出 → 重启验证”流程。
4. 异常场景输出中文提示且程序不崩溃；退出码符合约定；无调试输出、无被注释的旧代码、无未说明 TODO。
5. `README.md`、`docs/design.md`、`docs/defense-guide.md`、`docs/demo-data/`、`config/library.properties`、`AGENTS.md` 与代码行为一致。

### 2.7 与 PDF 题目及评分规则的对应

PDF 第 1 题要求的功能点与评分关注点（图书/读者管理、借还、逾期、库存、文件保存与加载、菜单交互、编写风格、设计方案、程序稳定性、编译使用说明）在第 12.2 节给出逐行追踪表（要求 → 实现类 → 测试关注点 → 文档章节）。本章的 FR/NFR 编号在追踪表中复用。

---

## 3. Java 快速入门（面向 C++/C# 开发者）

本章只解释本项目实际用到的 Java 特性，目标是让熟悉 C++/C# 与 OOP 的读者能读懂代码，而不是完整语言教程。

### 3.1 JDK、JVM、Maven、JAR

| 概念 | 作用 | 类比 |
|---|---|---|
| JDK 17 | 编译器 `javac` + 运行时 `java` + 标准库 | .NET SDK；C++ 编译器 + 运行时 |
| JVM | 执行编译后的字节码 `.class`，负责内存管理与垃圾回收（无手动 `delete`） | CLR |
| Maven | 依赖管理、编译、测试、打包 | MSBuild + NuGet；CMake + vcpkg |
| JAR | 把 `.class` 与元数据打成一个 zip 包；`pom.xml` 用 `maven-jar-plugin` 写入 `Main-Class: com.library.Main` | 带入口点的程序集 / 可执行包 |

`pom.xml` 关键配置：`maven.compiler.release=17`、UTF-8 编码、唯一依赖 `org.junit.jupiter:junit-jupiter`（`scope=test`，不会打进运行时产物）、`finalName=library-management-system`。构建命令见第 11.2 节。

### 3.2 包（package）与目录

- Java 用 `package com.library.service;` 声明命名空间，对应目录 `com/library/service`。它类似 C# 的 `namespace` 或 C++ 的 `namespace`，但**目录结构必须与包名一致**。
- 没有头文件：类的声明和实现都写在同一个 `.java` 文件里；本项目每个文件只放一个顶层 public 类型（内部类/枚举除外）。
- `import com.library.model.Book;` 类似 C# 的 `using`，但只引入指定类型；项目规范禁止通配符导入。
- `final class Book` 表示该类不可被继承（类似 C# 的 `sealed`）；`public final class CsvFileTransaction` 同理。

### 3.3 类、接口、方法与访问控制

- Java 的实例方法**默认是虚方法**（可被重写），不需要 C++ 的 `virtual`，也没有 C# 的 `virtual/override` 关键字对；重写时写 `@Override` 注解让编译器检查签名。`final` 方法/类不可重写。
- `interface` 只声明方法签名（本项目接口没有默认方法），类用 `implements` 实现，如 `CsvBookRepository implements BookRepository`。接口变量可以指向任意实现，这是本项目解耦的关键（如服务层只依赖 `BookRepository`）。
- 字段用 `private` 封装；`final` 字段只能赋值一次（类似 C# `readonly` / C++ `const` 成员）。`Book.bookId`、`Reader.readerId` 等创建后不可变。
- 构造器与类同名、无返回值；`this(...)` 可调用同类另一个构造器。本项目所有依赖通过**构造器注入**传入，并用 `Objects.requireNonNull` 防止空依赖。
- Java 17 的 `record` 是不可变数据载体，编译器自动生成构造器、访问器、`equals/hashCode/toString`。本项目用于 `BusinessRules`、查询条件 `BookSearchCriteria`/`ReaderSearchCriteria`、`CsvFilePayload`、`CsvUtils.CsvRow`。record 可以写“紧凑构造器”做校验/规范化，如 `BusinessRules` 中检查范围并把金额统一为 2 位小数。
- 没有析构函数，对象由垃圾回收器管理；需要显式关闭的资源使用 try-with-resources（3.7）。
- 静态工厂方法 `Book.restore(...)`、`Reader.restore(...)`、`BorrowRecord.restore(...)`、`BusinessRules.defaults()`、`BookSearchCriteria.empty()` 用于从持久化数据恢复或创建常用值。

### 3.4 字符串、金额与时间

- `String` 是不可变引用类型。**比较内容要用 `equals`**，不能用 `==`（`==` 比较引用身份；C# 的 `==` 被重载为值比较，这是常见坑）。判空常用 `raw == null`。
- 大小写转换统一传 `Locale.ROOT`（如 `toLowerCase(Locale.ROOT)`），避免不同系统区域设置导致匹配结果不同。
- `BigDecimal` 用于金额，类似 C# 的 `decimal`；但 `BigDecimal` 是不可变对象，运算返回新对象，必须显式指定精度与舍入模式（如 `setScale(2, RoundingMode.HALF_UP)`），比较大小用 `compareTo` 而不是 `equals`（`1.0` 与 `1.00` 的 `equals` 为假）。本项目从不使用 `double`/`float` 表示金额。
- `java.time` 替代 `Date/Calendar`：`LocalDate`（日期）、`LocalDateTime`（日期时间，本项目统一 `withNano(0)` 截断到秒）、`Clock`（可注入的时钟，测试用固定/可推进时钟）、`ChronoUnit.DAYS.between`（日差）、`DateTimeFormatter`（格式化与解析）。
- `Optional<T>` 只用于“可能不存在”的返回值（如 `findById`），不用于字段或参数。

### 3.5 枚举

Java 枚举是完整的类：可以有字段、构造器和方法。项目中的状态枚举都带中文显示名，例如：

```java
public enum BookStatus {
    ACTIVE("在架"),
    DELETED("已删除");
    private final String displayName;
    BookStatus(String displayName) { this.displayName = displayName; }
    public String getDisplayName() { return displayName; }
}
```

`valueOf("ACTIVE")` 由 `String` 解析为枚举（读取 CSV 时使用），`name()` 输出英文名（写 CSV 时使用）。`BorrowStatus` 不落盘，仅作为派生状态用于展示与筛选。

### 3.6 集合

- `List<T>` / `ArrayList<T>`：有序列表；`List.of(...)` 创建不可变列表，`List.copyOf(...)` 返回不可变副本。
- `Map<K,V>` / `LinkedHashMap<K,V>`：键值映射，`LinkedHashMap` 保持插入顺序，本项目仓储内部按主键存放实体。
- `Set<T>` / `HashSet<T>` / `TreeSet<T>`：`LibraryIntegrityValidator` 用 `HashSet` 检测重复的“读者|图书”组合，`ConfigLoader` 用 `TreeSet` 对未知配置键排序输出。
- 泛型是编译期检查，运行时擦除；不要把集合直接暴露给外部，仓储的 `findAll/snapshot` 都返回实体副本。

### 3.7 异常与资源管理

- Java 异常分 **checked**（必须 `throws` 或在编译期捕获，如 `IOException`）与 **unchecked**（`RuntimeException` 子类，无编译期强制）。本项目的业务受控异常 `LibraryException` 继承 `RuntimeException`，避免每层签名写 `throws`；编译器不强制捕获，但项目约定只在真正能处理的地方捕获。
- `try { ... } catch (XxxException e) { throw new DataAccessException(msg, e); }` 保留原始 `cause`；`throw` 重新抛出；`addSuppressed` 附加回滚期间的次级异常。项目禁止空吞异常；清理临时/备份文件使用 `deleteQuietly`，`Files.deleteIfExists` 失败时调用 `path.toFile().deleteOnExit()` 作为兜底，不改变主流程结果。
- **try-with-resources** 类似 C# 的 `using` 或 C++ 的 RAII：`try (Reader reader = Files.newBufferedReader(...)) { ... }` 在块结束时自动关闭实现了 `AutoCloseable` 的资源，即使抛异常也会关闭。`ConfigLoader` 读取属性文件即使用此语法。
- 用户可见消息一律中文；最外层 `Main` 只把受控异常转成简洁提示，不打印堆栈。

### 3.8 注解、函数式接口与 JUnit 5

- 注解（`@Override`、`@FunctionalInterface`、`@Test`）是元数据，不是代码生成器。`@FunctionalInterface` 标记只有一个抽象方法的接口（如 `CsvFileTransaction.FileReplacer`），可用 lambda 或方法引用实现（`CsvFileTransaction::moveReplacing`）。
- JUnit 5 测试类是普通类，`@Test` 标记测试方法，`@TempDir` 注入临时目录，断言来自 `org.junit.jupiter.api.Assertions`。测试位于 `src/test/java`，不进入 JAR。

### 3.9 没有框架的依赖注入

本项目不使用 Spring。`Main` 作为**组合根**：`new` 出配置、三个 CSV 仓储、保存协调器、三个服务与控制台应用，再把这些对象通过构造器逐层传入。服务依赖的是接口（`BookRepository`、`FileCommitCoordinator`、`ConsoleIO`）和可注入的 `Clock`，因此测试可以替换时钟、输入输出或文件替换动作，而无需修改业务代码。

| 主题 | C++ / C# 经验 | 本项目 Java 写法 |
|---|---|---|
| 命名空间 | `namespace` | `package` + 与目录一致的路径 |
| 头文件 | `.h` + `.cpp` | 单一 `.java` 文件 |
| 虚函数 | `virtual` / `override` | 默认虚方法 + `@Override` |
| 只读 | `const` / `readonly` | `final`；`record` 组件 |
| 字符串比较 | `==`（C# 重载） | `equals` |
| 枚举 | 枚举 + 辅助类 | 可带字段和方法的 `enum` |
| 资源释放 | RAII / `using` | try-with-resources |
| 小数金额 | `decimal` | `BigDecimal` |
| 时间 | `DateTime` | `java.time` + 注入 `Clock` |
| 异常强制 | C# 无 checked；C++ 无 | Java 有 checked，但项目统一用 unchecked |
| 依赖注入 | 手工构造或框架 | 构造器注入 + `Main` 组合根 |

---

## 4. 架构设计

### 4.1 分层结构

```mermaid
flowchart TD
    MAIN["Main 组合根：参数解析、配置、组装、退出码"]
    UI["ui 层：ConsoleApp / AdminMenu / ReaderMenu / InputReader / ConsoleIO / ViewFormatter / TableFormatter"]
    SVC["service 层：BookService / ReaderService / BorrowService / LibraryIntegrityValidator"]
    REPO["repository 层：BookRepository / ReaderRepository / BorrowRecordRepository / CSV 实现 / CsvUtils / FileCommitCoordinator / CsvFileTransaction"]
    MODEL["model 层：Book / Reader / BorrowRecord / 枚举 / 查询条件"]
    CFG["config 层：BusinessRules / ConfigLoader"]
    EXU["exception 层：LibraryException 体系；util 层：ValidationUtils / IdGenerator"]

    MAIN --> UI
    MAIN --> SVC
    MAIN --> REPO
    MAIN --> CFG
    UI --> SVC
    SVC --> REPO
    SVC --> MODEL
    SVC --> CFG
    REPO --> MODEL
    MODEL --> EXU
    SVC --> EXU
    REPO --> EXU
    CFG --> EXU
    UI --> EXU
```

图示说明：调用方向自上而下。控制台菜单只调用服务层公共方法；服务层只通过仓储接口与保存协调器接口访问数据，不接触文件路径、CSV 语法；仓储层把实体序列化为 CSV 文本并负责加载/提交；模型层只保留字段、校验和领域行为，不依赖服务与仓储；`config` 被 `Main` 与服务层读取；异常与校验工具被各层共享。`Main` 是唯一允许同时 `new` 各层实现类的地方。

### 4.2 包职责与主要类

| 包 | 主要类 | 职责 | 禁止事项 |
|---|---|---|---|
| `com.library` | `Main` | 解析 `--data-dir`，加载配置，创建仓储并做启动一致性校验，组装服务与 `ConsoleApp`，映射退出码 | 不承载业务规则 |
| `com.library.config` | `BusinessRules`、`ConfigLoader` | 不可变业务规则（借阅上限、借期、日罚款）；读取可选 `library.properties` 并校验，键缺失使用默认值 | 不依赖 UI/仓储 |
| `com.library.model` | `Book`、`Reader`、`BorrowRecord`、`BookStatus`、`ReaderStatus`、`BorrowStatus`、`BookSearchCriteria`、`ReaderSearchCriteria` | 实体字段、基础校验、库存/状态/罚金领域行为与派生计算 | 不做文件 I/O、不打印控制台、不依赖 service/repository |
| `com.library.repository` | `BookRepository`、`ReaderRepository`、`BorrowRecordRepository`、三个 `Csv*Repository`、`CsvUtils`、`FileCommitCoordinator`、`CsvFileTransaction`、`CsvFilePayload` | CSV 加载/解析/渲染、主键索引、文件保存单元与回滚，把文件问题包装为 `DataAccessException` | 不决定“能否借书/删除”，不修改业务规则 |
| `com.library.service` | `BookService`、`ReaderService`、`BorrowService`、`LibraryIntegrityValidator` | 业务校验、跨实体流程编排、快照/恢复、查询筛选与排序；`LibraryIntegrityValidator` 负责启动阶段跨文件校验 | 不直接打印 `System.out`，不解析菜单编号，不暴露 CSV 细节 |
| `com.library.ui` | `ConsoleApp`、`AdminMenu`、`ReaderMenu`、`ConsoleIO`、`StreamConsoleIO`、`InputReader`、`ViewFormatter`、`TableFormatter` | 菜单、输入解析与重试、确认、表格展示、捕获 `LibraryException` 输出中文提示 | 不直接改实体或写仓储，不重复业务规则 |
| `com.library.exception` | `LibraryException`、`ValidationException`、`BusinessException`、`DataAccessException` | 受控异常体系与中文消息 | 不静默吞掉业务异常 |
| `com.library.util` | `ValidationUtils`、`IdGenerator` | 统一的字段校验/规范化、实体编号生成 | 不放置借阅、库存、逾期等流程规则 |

### 4.3 依赖规则与组合根

依赖方向为 `ui → service → repository → model`，`Main` 负责组装，`service` 之间不互相依赖（`BookService`、`ReaderService` 都只读 `BorrowRecordRepository` 统计未归还数，跨实体写操作集中在 `BorrowService`）。所有业务类使用构造器注入，依赖字段为 `private final`；唯一可选扩展点是 `FileCommitCoordinator` 接口与 `Clock`、`ConsoleIO` 抽象。

`Main.run(String[] args, Clock clock, ConsoleIO io, Path configFile)` 的组装顺序：

1. `parseDataDir(args)` 解析 `--data-dir`，非法参数打印 `[参数错误] ...` 与两行用法并返回 `2`。
2. `new ConfigLoader().load(configFile)` 得到不可变 `BusinessRules`；失败抛出 `LibraryException`/`DataAccessException`。
3. 依次创建 `CsvBookRepository(dataDir.resolve("books.csv"))`、`CsvReaderRepository(dataDir.resolve("readers.csv"))`、`CsvBorrowRecordRepository(dataDir.resolve("borrow-records.csv"))`——构造器立即加载并做单表行级校验。
4. `LibraryIntegrityValidator.validate(bookRepository, readerRepository, recordRepository)` 做跨文件不变量校验。
5. `FileCommitCoordinator commitCoordinator = new CsvFileTransaction();`
6. 创建 `BookService(bookRepository, recordRepository, commitCoordinator)`、`ReaderService(readerRepository, recordRepository, commitCoordinator, clock)`、`BorrowService(bookRepository, readerRepository, recordRepository, rules, clock, commitCoordinator)`。
7. `new ConsoleApp(bookService, readerService, borrowService, io, clock).run()` 并返回其退出码。
8. 捕获 `LibraryException` 打印 `[启动失败] <消息>` 返回 `1`；捕获其他 `RuntimeException` 打印 `[系统错误] 系统发生未预期错误，程序终止。` 返回 `1`。

`main` 方法只做一件事：以 `Clock.systemDefaultZone()`、`StreamConsoleIO.standard()`、`Path.of("config","library.properties")` 调用 `run` 并 `System.exit`。把时钟、IO、配置路径作为 `run` 的参数，测试可以在不启动 JVM 子进程的情况下驱动整个应用。

### 4.4 仓储抽象与保存协调器

三个仓储接口结构一致，只暴露按主键存取与持久化所需的最小方法：

| 方法 | 语义 |
|---|---|
| `List<Entity> findAll()` | 返回全部记录（含逻辑删除）的副本，按业务编号升序 |
| `Optional<Entity> findById(String id)` | 返回指定编号的副本，空编号或不存在返回 `Optional.empty()` |
| `String nextId()` | 基于内存中同类型全部编号（含已删除）调用 `IdGenerator.nextId` 生成下一个编号 |
| `void put(Entity e)` | 以副本形式写入/替换内存集合，**不直接写磁盘** |
| `List<Entity> snapshot()` / `void restore(List<Entity>)` | 保存/恢复内存深拷贝快照，用于保存失败回滚 |
| `CsvFilePayload prepareWrite()` | 把当前内存全部数据排序并渲染为完整 CSV 文本（含表头），附带目标绝对路径 |

`FileCommitCoordinator` 只有一个方法 `void commit(List<CsvFilePayload> payloads)`；实现 `CsvFileTransaction` 负责把一组文件作为同一保存单元提交（详见 7.5）。服务层只面向 `FileCommitCoordinator` 接口编程，不感知 `.tmp` 与 `.bak` 文件。`CsvFileTransaction` 内部定义包私有的函数式接口 `FileReplacer` 与包私有构造器，默认实现使用 `ATOMIC_MOVE`（不支持时回退为 `REPLACE_EXISTING`），测试可注入在第二次替换时抛异常的替换器来验证回滚。

### 4.5 启动一致性校验器

`LibraryIntegrityValidator.validate` 是静态工具类，放在 `service` 包中，由 `Main` 在三个仓储加载完成后、任何服务开始工作前调用。它只读取仓储返回的副本，不修改数据。校验项：

- 非空 ISBN 在全部图书（含已删除）中唯一；
- 每条借阅记录的 `bookId`、`readerId` 都指向已存在的图书和读者；
- 未归还记录只能引用 `ACTIVE` 的图书与读者；
- 同一读者对同一图书最多一条未归还记录；
- 对 `ACTIVE` 图书校验 `availableCopies == totalCopies - 该图书未归还记录数`；
- 对 `DELETED` 图书只校验 `availableCopies == 0`（未归还记录引用已删除对象已在前一项被拒绝，因此已删除图书的未归还数必为 0）。

任意一项失败抛出 `DataAccessException`，消息以 `数据一致性校验失败：` 开头并包含相关业务编号；`Main` 捕获后打印 `[启动失败] ...` 并以 `1` 退出，不会进入半加载状态，也不会覆盖原文件。

### 4.6 OOP 原则的体现与框架取舍

| 原则 | 体现位置 |
|---|---|
| 封装 | `Book`/`Reader`/`BorrowRecord` 字段全部私有，库存、状态、罚款只能通过 `borrowCopy()`、`returnCopy()`、`updateInfo(...)`、`markDeleted(...)`、`markReturned(...)` 等领域方法变化；仓储返回 `copy()` 副本，调用方无法通过返回值篡改仓储内部对象 |
| 抽象 | `BookRepository`、`ReaderRepository`、`BorrowRecordRepository`、`FileCommitCoordinator`、`ConsoleIO` 都是接口；服务层不依赖 CSV 实现；`FileReplacer` 是测试接缝 |
| 单一职责 | 每个类聚焦一个变化原因：`CsvUtils` 只管 CSV 语法；`CsvFileTransaction` 只管文件保存单元；`BookService` 只管图书业务；`ViewFormatter` 只管展示；`InputReader` 只管输入解析 |
| 低耦合 | 依赖方向单向，跨层只依赖接口与不可变值对象（`BusinessRules`、查询条件、`CsvFilePayload`）；时间、IO、文件替换全部可注入 |
| 组合优于继承 | 业务类全部为 `final` 类并通过组合持有依赖；除异常体系外没有继承层次；状态差异用枚举 + 方法表达 |

**为什么不用 Spring、数据库、GUI**：课程规范明确限定单机、单进程、纯 JDK、CSV 持久化且零第三方运行时依赖；引入框架会掩盖对象组装与生命周期这一课程核心考点，也不利于学生理解构造器注入。图书/读者/借阅关系简单、数据量小、无并发需求，CSV 足以展示文件持久化、原子替换与回滚；控制台菜单足以展示输入校验与异常处理，图形界面与登录认证属于明确的超出范围项。

---

## 5. 领域模型设计

### 5.1 领域类图

```mermaid
classDiagram
    class Book {
        -String bookId
        -String isbn
        -String title
        -String author
        -String category
        -int totalCopies
        -int availableCopies
        -BookStatus status
        +updateInfo(isbn, title, author, category, newTotalCopies, activeLoanCount) void
        +borrowCopy() void
        +returnCopy() void
        +markDeleted(activeLoanCount) void
        +isActive() boolean
        +copy() Book
    }
    class Reader {
        -String readerId
        -String name
        -String phone
        -String email
        -ReaderStatus status
        -LocalDate registeredDate
        +updateContact(name, phone, email) void
        +markDeleted(activeLoanCount) void
        +isActive() boolean
        +copy() Reader
    }
    class BorrowRecord {
        -String recordId
        -String bookId
        -String readerId
        -LocalDateTime borrowedAt
        -LocalDate dueDate
        -LocalDateTime returnedAt
        -int overdueDays
        -BigDecimal fine
        +markReturned(returnAt, dailyFineRate) void
        +isOverdue(today) boolean
        +statusOn(today) BorrowStatus
        +overdueDaysOn(today) int
        +isReturned() boolean
        +copy() BorrowRecord
    }
    class BookStatus {
        <<enumeration>>
        ACTIVE
        DELETED
    }
    class ReaderStatus {
        <<enumeration>>
        ACTIVE
        DELETED
    }
    class BorrowStatus {
        <<enumeration>>
        BORROWED
        OVERDUE
        RETURNED
    }
    Book --> BookStatus : status
    Reader --> ReaderStatus : status
    Book "1" --> "0..*" BorrowRecord : bookId 引用
    Reader "1" --> "0..*" BorrowRecord : readerId 引用
    BorrowRecord ..> BorrowStatus : statusOn 派生
```

图示说明：借阅记录**按编号引用**图书与读者，而不是持有对象引用。原因有三：CSV 中只保存 `book_id`/`reader_id`；图书或读者被逻辑删除后，历史记录仍可通过编号解析出名称；`BorrowRecord` 自身不依赖仓储，保持纯领域对象。`BorrowStatus` 不在实体字段中出现，`BorrowRecord.statusOn(today)` 根据 `returnedAt`、`dueDate`、`today` 实时返回。

### 5.2 `Book`

| 字段 | 类型 | 约束与说明 |
|---|---|---|
| `bookId` | `String` | 主键，`B` + 6 位数字；构造后不可变（`final`） |
| `isbn` | `String`（可空） | `ValidationUtils.normalizeIsbn`：空串/null → `null`；去首尾空格、去 `-` 和空格、转大写；必须匹配 `\d{9}[\dX]` 或 `\d{13}` |
| `title` | `String` | 必填，去首尾空格，长度 1–100，不含换行 |
| `author` | `String` | 必填，长度 1–50，不含换行 |
| `category` | `String` | 必填，长度 1–30，不含换行 |
| `totalCopies` | `int` | 1–9999 |
| `availableCopies` | `int` | `0 ≤ availableCopies ≤ totalCopies`，仅由领域方法修改 |
| `status` | `BookStatus` | 新建为 `ACTIVE` |

- `new Book(...)` 用于新增：可借册数初始化为 `totalCopies`。
- `Book.restore(...)` 用于从 CSV 恢复，允许指定 `availableCopies` 与 `status`；跨实体校验交给 `LibraryIntegrityValidator`。
- `updateInfo(isbn, title, author, category, newTotalCopies, activeLoanCount)`：要求图书 `ACTIVE`，重算 `availableCopies = newTotalCopies - activeLoanCount`。
- `borrowCopy()`：要求 `ACTIVE` 且 `availableCopies > 0`，可借减一。
- `returnCopy()`：要求 `ACTIVE` 且 `availableCopies < totalCopies`，可借加一。
- `markDeleted(activeLoanCount)`：要求 `ACTIVE` 且 `activeLoanCount == 0`，状态置 `DELETED`，`availableCopies = 0`，保留 `totalCopies` 与 ISBN。
- 字段校验失败抛 `ValidationException`；对已删除对象或破坏库存不变量的调用抛 `IllegalArgumentException`（服务层已前置拦截并转为业务异常）。

### 5.3 `Reader`

| 字段 | 类型 | 约束与说明 |
|---|---|---|
| `readerId` | `String` | 主键，`R` + 6 位数字，不可变 |
| `name` | `String` | 必填，去首尾空格，1–50，不含换行 |
| `phone` | `String` | 必填，去首尾空格，长度 5–20，仅允许数字、空格、`+`、`-`，且至少包含 5 位数字；不要求唯一 |
| `email` | `String`（可空） | 空串/null → `null`；非空时去空格、长度 ≤ 100 且匹配 `^[^@\s]+@[^@\s]+\.[^@\s]+$` |
| `status` | `ReaderStatus` | 新建为 `ACTIVE` |
| `registeredDate` | `LocalDate` | 创建时由 `LocalDate.now(clock)` 取得，不可变（`final`） |

`updateContact(name, phone, email)` 先检查 `ACTIVE` 再整体校验并赋值；`markDeleted(activeLoanCount)` 要求 `ACTIVE` 且未归还数为 0，仅把状态置为 `DELETED`；`restore(...)` 用于 CSV 恢复。

### 5.4 `BorrowRecord`

| 字段 | 类型 | 约束与说明 |
|---|---|---|
| `recordId` | `String` | 主键，`BR` + 6 位数字，不可变 |
| `bookId` | `String` | `B` + 6 位数字，不可变 |
| `readerId` | `String` | `R` + 6 位数字，不可变 |
| `borrowedAt` | `LocalDateTime` | 借出时间，构造时 `withNano(0)` 截断到秒，不可变 |
| `dueDate` | `LocalDate` | 应还日期，不早于借出日期；创建时为 `borrowedAt.toLocalDate().plusDays(loanPeriodDays)` |
| `returnedAt` | `LocalDateTime`（可空） | `null` 表示未归还；非空时不得早于 `borrowedAt`，截断到秒 |
| `overdueDays` | `int` | 未归还为 0；归还时按公式固化 |
| `fine` | `BigDecimal` | 未归还为 `0.00`；归还时按公式固化，非负且最多 2 位小数 |

构造/恢复时校验字段组合一致性：

- 未归还记录（`returnedAt == null`）：必须 `overdueDays == 0` 且 `fine.compareTo(BigDecimal.ZERO) == 0`，内部存为 `0.00`。
- 已归还记录：`returnedAt` 不得早于 `borrowedAt`；`overdueDays` 必须等于按 `dueDate` 与 `returnedAt.toLocalDate()` 计算出的天数；`fine` 必须非负、`scale ≤ 2`，构造器用 `setScale(2, RoundingMode.UNNECESSARY)` 规范化（例如 `1.5` 归一为 `1.50`，`1.500` 因小数位超限被拒绝）。
- 任意不满足抛 `ValidationException`，由仓储包装为带文件路径和行号的 `DataAccessException`。

派生行为（均需非空 `today`）：

| 方法 | `returnedAt != null` | `returnedAt == null` |
|---|---|---|
| `statusOn(today)` | `RETURNED` | `today > dueDate` 时 `OVERDUE`，否则 `BORROWED` |
| `overdueDaysOn(today)` | 返回固化的 `overdueDays` | `today > dueDate` 时 `DAYS.between(dueDate, today)`，否则 `0` |
| `isOverdue(today)` | `false` | `today > dueDate` 时为 `true` |

`markReturned(returnAt, dailyFineRate)` 只允许从未归还变为已归还一次：重复归还、空时间、负罚款、归还时间早于借出时间均抛 `IllegalArgumentException`；成功时截断纳秒，计算并固化：

```text
overdueDays = max(0, ChronoUnit.DAYS.between(dueDate, returnAt.toLocalDate()))
fine        = dailyFineRate × overdueDays，setScale(2, RoundingMode.HALF_UP)
```

`copy()` 通过私有恢复构造器生成深拷贝，`overdueDays` 与 `fine` 的使用方无法直接修改内部状态。

### 5.5 枚举与查询条件

| 类型 | 取值 / 字段 | 说明 |
|---|---|---|
| `BookStatus` | `ACTIVE("在架")`、`DELETED("已删除")` | CSV 存 `name()`，界面显示 `getDisplayName()` |
| `ReaderStatus` | `ACTIVE("正常")`、`DELETED("已删除")` | 同上 |
| `BorrowStatus` | `BORROWED("借阅中")`、`OVERDUE("逾期未还")`、`RETURNED("已归还")` | 不持久化；“借阅中”不含逾期记录 |
| `BookSearchCriteria` | `keyword`、`category`（构造时 `null → ""` 并 `trim()`）、`availableOnly` | `empty()` 返回无条件条件 |
| `ReaderSearchCriteria` | `keyword`（构造时 `null → ""` 并 `trim()`） | `empty()` 返回无条件条件 |

### 5.6 核心不变量

1. **编号规则**：`bookId = B + 6位数字`、`readerId = R + 6位数字`、`recordId = BR + 6位数字`；`IdGenerator.nextId` 取同类型全部已有编号（含已删除）数值后缀最大值加一，左补零；最大值为 `999999` 时再新增抛 `BusinessException("...编号已达到上限 999999，无法继续新增")`，不回绕、不复用。
2. **库存等式**：对 `ACTIVE` 图书，`availableCopies = totalCopies - 该图书未归还记录数`；对 `DELETED` 图书，`availableCopies = 0` 且不得存在未归还记录（`totalCopies` 保留用于历史追溯）；借书减一、还书加一、改总数重算，均通过领域方法保证。
3. **唯一未归还借阅**：同一读者对同一图书最多一条 `returnedAt == null` 的记录。
4. **引用有效性**：任何未归还记录不得引用 `DELETED` 图书或读者；已归还记录永久保留对历史对象的编号引用。
5. **逻辑删除**：删除不物理移除记录；图书删除后 `status=DELETED`、`availableCopies=0`，保留总数与 ISBN；读者删除后 `status=DELETED`；删除对象不可再借、不可改、不可再次删除，默认查询不可见。
6. **时间与固值语义**：`borrowedAt`/`returnedAt` 精确到秒；`borrow.max-active` 在每次借书时按当时配置校验；`loan.period-days` 只影响之后新借阅的应还日期，已生成记录的 `dueDate` 不变；`fine.daily-rate` 在归还时按当时生效的配置计算罚款并固化，已归还记录的 `overdueDays`、`fine` 永不重算（当前 CSV 表头不保存费率快照）。未归还记录的逾期天数是展示时动态计算值，不写回文件。
7. **未归还记录字段组合**：`returnedAt == null ⇒ overdueDays == 0 且 fine == 0.00`。

### 5.7 为什么使用私有字段与领域行为方法

- **防止绕过规则**：如果 `Book.availableCopies` 有 public setter，UI 或其他服务可以直接把它改成任意值；只允许通过 `borrowCopy/returnCopy/updateInfo/markDeleted` 修改，库存不变量在实体内部自我维持。
- **防止别名污染**：仓储 `put` 与 `findById/findAll` 都复制对象，服务层在 `copy()` 上修改后再 `put`，保存失败时 `restore(snapshot)` 能完整还原，而不会因为共享引用导致“快照也被改了”。
- **把“数据是否自洽”编码进模型**：`BorrowRecord` 构造器校验状态组合，损坏的 CSV 行在加载阶段即被拒绝，而不是在业务运行时产生奇怪状态。
- **异常分层**：模型用 `ValidationException` 表示字段错误，用 `IllegalArgumentException` 表示编程错误/内部不变量被破坏；服务层先做业务判断并以 `BusinessException` 给出带上下文的中文提示，再调用模型方法。

---

## 6. 核心业务流程与规则

### 6.1 借书（`BorrowService.borrowBook`）

入口：管理员在“借阅管理 → 办理借书”输入读者编号与图书编号；读者端选“借书”时以当前读者编号调用同一个 `borrowBook(reader.getReaderId(), bookId)`。

```mermaid
flowchart TD
    S(["borrowBook(readerId, bookId)"]) --> R1{"1 读者存在且为 ACTIVE？"}
    R1 -- "否" --> E1["BusinessException：读者不存在 / 已删除"]
    R1 -- "是" --> R2{"2 图书存在且为 ACTIVE？"}
    R2 -- "否" --> E2["BusinessException：图书不存在 / 已删除"]
    R2 -- "是" --> R3{"3 该读者对该图书无未归还记录？"}
    R3 -- "否" --> E3["BusinessException：已借阅且尚未归还"]
    R3 -- "是" --> R4{"4 该读者无任何逾期未还记录？"}
    R4 -- "否" --> E4["BusinessException：存在逾期未还记录，先归还"]
    R4 -- "是" --> R5{"5 未归还总数小于 borrow.max-active？"}
    R5 -- "否" --> E5["BusinessException：已达到借阅上限"]
    R5 -- "是" --> R6{"6 图书 availableCopies 大于 0？"}
    R6 -- "否" --> E6["BusinessException：无可借库存"]
    R6 -- "是" --> M["保存快照 -> 生成 BR 编号与记录 -> 图书副本 borrowCopy -> 两个仓储 put -> commit 两个文件"]
    M --> OK(["返回 BorrowRecord 副本"])
    M -. "保存失败" .-> RB["恢复图书与记录快照 -> 重新抛出 DataAccessException"]
```

| 步骤 | 校验内容 | 失败提示（模式） |
|---|---|---|
| 0 | 读者编号去空格后非空 | `借阅失败：读者编号不能为空` |
| 1 | `readerRepository.findById` 存在且 `isActive()` | `借阅失败：读者不存在：R...` / `借阅失败：读者已删除，不能借阅：R...` |
| 2 | 图书编号非空；`bookRepository.findById` 存在且 `isActive()` | `借阅失败：图书编号不能为空` / `图书不存在：B...` / `图书已删除，不能借阅：B...` |
| 3 | 遍历全部记录，不存在同一 `readerId + bookId` 且未归还 | `借阅失败：读者 R... 已借阅《书名》（B...）且尚未归还` |
| 4 | 遍历该读者未归还记录，任一条 `isOverdue(today)` 即拒绝 | `借阅失败：读者 R... 存在逾期未还记录（BR...，图书 B...），请先归还后再借阅` |
| 5 | 步骤 4 同时统计的未归还数 `< rules.maxActiveLoans()` | `借阅失败：读者 R... 当前未归还 N 本，已达到借阅上限 M 本` |
| 6 | `book.getAvailableCopies() > 0` | `借阅失败：图书《书名》（B...）当前无可借库存` |

六步校验全部针对只读副本执行并**先于任何修改**，任一失败都不会产生写入。全部通过后：

1. 取 `now = LocalDateTime.now(clock).withNano(0)`、`today = now.toLocalDate()`；
2. 分别对 `bookRepository` 与 `recordRepository` 做 `snapshot()`；
3. 生成 `recordId = recordRepository.nextId()`，`new BorrowRecord(recordId, bookId, readerId, now, today.plusDays(rules.loanPeriodDays()))`；
4. `book.copy().borrowCopy()`，分别 `put` 更新后的图书副本与记录；
5. `commitCoordinator.commit(List.of(bookRepository.prepareWrite(), recordRepository.prepareWrite()))`；
6. 任一步抛 `RuntimeException`（包括 `DataAccessException`），`catch` 中恢复两个快照并重新抛出；成功则返回 `record.copy()`。

示例：规则为默认值（上限 5、借期 30 天、日罚款 0.50）时，读者于 2026-01-01 09:00:00 借出第一本图书，记录为 `BR000001`，`borrowedAt = 2026-01-01T09:00:00`，`dueDate = 2026-01-31`；读者此时未归还数为 1，再借 4 本可以达到 5 本，借第 6 本被步骤 5 拒绝。若该读者任一未归还记录的 `today > dueDate`，即使未达上限也在步骤 4 被拒绝。

### 6.2 还书与逾期处理（`returnBook` / `returnBookForReader`）

管理员端调用 `BorrowService.returnBook(recordId)`（`requiredReaderId = null`）；读者端调用 `returnBookForReader(reader.getReaderId(), recordId)`，两者都进入 `returnBookInternal(recordId, requiredReaderId)`。

```mermaid
sequenceDiagram
    participant UI as AdminMenu / ReaderMenu
    participant SVC as BorrowService
    participant REC as BorrowRecordRepository
    participant BOOK as BookRepository
    participant DOM as BorrowRecord / Book 副本
    participant TX as CsvFileTransaction
    UI->>SVC: returnBookForReader(readerId, recordId)
    SVC->>REC: findById(recordId)
    REC-->>SVC: Optional<BorrowRecord> 副本
    Note over SVC: 校验编号非空、记录存在、未归还、归属读者、图书存在且 ACTIVE、returnAt 不早于 borrowedAt
    SVC->>SVC: bookRepository.snapshot() + recordRepository.snapshot()
    SVC->>DOM: existing.copy()
    SVC->>DOM: markReturned(returnAt, rules.dailyFineRate())
    SVC->>DOM: book.copy().returnCopy()
    SVC->>BOOK: put(updatedBook)
    SVC->>REC: put(updatedRecord)
    SVC->>TX: commit([books.csv, borrow-records.csv])
    alt 提交成功
        TX-->>SVC: 返回
        SVC-->>UI: 返回记录副本（含固化后的 overdueDays、fine）
    else 提交失败
        TX-->>SVC: DataAccessException（磁盘已回滚）
        SVC->>BOOK: restore(booksBefore)
        SVC->>REC: restore(recordsBefore)
        SVC-->>UI: 重新抛出 DataAccessException
    end
```

`returnBookInternal` 的检查顺序与失败提示：

| 检查 | 失败提示（模式） |
|---|---|
| 记录编号非空 | `归还失败：借阅记录编号不能为空` |
| 记录存在 | `归还失败：借阅记录不存在：BR...` |
| 未归还 | `归还失败：借阅记录 BR... 已经归还，不能重复归还` |
| 读者端记录归属 | `归还失败：不能归还其他读者的借阅记录 BR...` |
| 关联图书存在且 `ACTIVE` | `归还失败：借阅记录关联的图书不存在：B...` / `...已删除，数据异常：B...` |
| 当前时间不早于借出时间 | `归还失败：当前时间早于借出时间，无法归还记录 BR...` |

通过后对副本调用 `markReturned(returnAt, rules.dailyFineRate())` 与 `returnCopy()`，两个仓储 `put` 后作为同一保存单元提交；失败时恢复两份快照。归还操作不改写 `readerId`，也不允许对已归还记录重复加库存。

**逾期计算与边界示例**（默认日罚款 `0.50`）：

| 场景 | 借出日期 | 应还日期 `dueDate` | 归还日期 | `overdueDays` | `fine` |
|---|---|---|---|---:|---:|
| 到期日前归还 | 2026-01-01 | 2026-01-31 | 2026-01-30 | 0 | 0.00 |
| 到期日当天归还 | 2026-01-01 | 2026-01-31 | 2026-01-31 | 0 | 0.00 |
| 逾期次日归还 | 2026-01-01 | 2026-01-31 | 2026-02-01 | 1 | 0.50 |
| 逾期多日归还 | 2026-01-01 | 2026-01-31 | 2026-02-02 | 2 | 1.00 |

验证：`ChronoUnit.DAYS.between(2026-01-31, 2026-02-02) = 2`，罚款 `0.50 × 2 = 1.00`（`setScale(2, HALF_UP)`）。计算只取归还时刻的日期部分，时分秒不影响逾期天数。未归还记录在列表中的“逾期天数”由 `overdueDaysOn(today)` 实时计算，不写回 CSV；罚款只在归还时固化，之后修改配置不会重算。

### 6.3 图书管理规则

| 操作 | 服务方法 | 关键规则与实现 |
|---|---|---|
| 新增 | `BookService.addBook(isbn, title, author, category, totalCopies)` | 先对图书仓储 `snapshot()`；`bookRepository.nextId()`；`new Book(...)` 完成字段校验与 ISBN 规范化；`ensureUniqueIsbn(isbn, null)` 在 `findAll()`（含已删除）中检查重复，重复抛 `BusinessException("ISBN 已存在：...（已由图书 B... 使用，已删除图书同样占用 ISBN）")`；`put` 后提交 `books.csv`；异常恢复快照 |
| 修改 | `BookService.updateBook(bookId, isbn, title, author, category, totalCopies)` | 仅 `ACTIVE`（`requireActiveBook`：空编号/不存在/已删除均抛 `BusinessException`）；统计该图书未归还数 `activeLoanCount`；`totalCopies` 超出 1–9999 抛 `ValidationException`；低于未归还数抛 `BusinessException("修改失败：图书 B... 当前有 N 本未归还，馆藏总册数不能少于 N")`；在副本上 `updateInfo`；`ensureUniqueIsbn(updated.getIsbn(), updated.getBookId())` 排除自身；`put` + 提交 `books.csv` |
| 删除 | `BookService.deleteBook(bookId)` | 仅 `ACTIVE`；未归还数 > 0 抛 `BusinessException("删除失败：图书 B...《书名》仍有 N 本未归还，不能删除")`；副本 `markDeleted(0)` 后 `put` + 提交 `books.csv`；UI 在调用前已做确认，未确认不触达服务层 |
| 查询 | `listActiveBooks()` / `searchBooks(BookSearchCriteria)` | 只保留 `ACTIVE`；关键词 `toLowerCase(Locale.ROOT)` 后对 `title`、`author`、`category`、`isbn`（非空时）做子串匹配；`category` 非空时对分类做忽略大小写的**精确**匹配；`availableOnly` 为真时仅保留 `availableCopies > 0`；多个条件同时满足；仓储 `findAll()` 已按 `bookId` 升序，过滤后保持顺序并返回 `List.copyOf` |

`BookService.getActiveBook` 供 UI 修改/删除前读取当前值；`findBookIncludingDeleted` 仅用于历史借阅记录解析书名，找不到时展示层显示 `(未知图书)`。

### 6.4 读者管理规则

| 操作 | 服务方法 | 关键规则与实现 |
|---|---|---|
| 注册 | `ReaderService.registerReader(name, phone, email)` | 快照；`readerRepository.nextId()`；`new Reader(readerId, name, phone, email, LocalDate.now(clock))` 校验字段并把空邮箱规范化为 `null`；`put` + 提交 `readers.csv`；异常恢复快照 |
| 修改 | `ReaderService.updateReader(readerId, name, phone, email)` | 仅 `ACTIVE`（`requireActiveReader`）；副本 `updateContact(...)`；`put` + 提交 `readers.csv`；`name`、`phone`、`email` 全部按传入值校验，Email 传 `null` 即清空 |
| 删除 | `ReaderService.deleteReader(readerId)` | 仅 `ACTIVE`；未归还数 > 0 抛 `BusinessException("删除失败：读者 R...（姓名）仍有 N 本未归还，不能删除")`；副本 `markDeleted(0)` 后 `put` + 提交 `readers.csv` |
| 查询 | `listActiveReaders()` / `searchReaders(ReaderSearchCriteria)` | 只保留 `ACTIVE`；关键词对 `readerId`、`name`、`phone` 做忽略大小写的子串匹配，空串不过滤；按 `readerId` 升序返回不可变副本列表 |

UI 在修改读者时对空输入保持原值，输入 `-` 表示清空邮箱；删除前同样二次确认。

### 6.5 借阅记录查询

| 场景 | 服务方法 | 规则 |
|---|---|---|
| 管理员全部记录 | `BorrowService.listAllRecords()` | 返回全部记录副本，按 `recordId` 升序 |
| 管理员组合筛选 | `BorrowService.searchRecords(readerId, bookId, status)` | `readerId`、`bookId` 去空格后非空才过滤（精确相等）；`status` 非空时用 `record.statusOn(LocalDate.now(clock))` 实时派生后比较；条件同时满足；结果保持 `recordId` 升序 |
| 读者当前借阅 | `BorrowService.listCurrentLoans(readerId)` | 该读者 `returnedAt == null` 的全部记录（含借阅中与逾期未还），按 `recordId` 升序 |
| 读者历史记录 | `BorrowService.listReaderHistory(readerId)` | 该读者全部记录（含已归还），按 `recordId` 升序 |

状态筛选选项：`0 全部`（`null`）、`1 借阅中`（`BORROWED`）、`2 逾期未还`（`OVERDUE`）、`3 已归还`（`RETURNED`）。`BORROWED` 不包含逾期记录。展示时 `ViewFormatter.formatRecords` 通过 `BookService.findBookIncludingDeleted`、`ReaderService.findReaderIncludingDeleted` 解析图书名称与读者姓名，历史记录在对象被逻辑删除后仍可读。

### 6.6 保存失败回滚流程

```mermaid
flowchart TD
    A["服务方法：snapshot() 记录内存快照"] --> B["在副本上执行业务变更并 put 到内存仓储"]
    B --> C["prepareWrite() 生成受影响文件的完整 CSV 载荷"]
    C --> D["CsvFileTransaction.commit(payloads)"]
    D --> E{"阶段 1：全部写 .tmp 成功？"}
    E -- "否" --> F["删除 .tmp；抛 DataAccessException（数据未修改）"]
    E -- "是" --> G{"阶段 2：复制已存在目标为 .bak 成功？"}
    G -- "否" --> H["删除 .tmp 与 .bak；抛 DataAccessException（数据未修改）"]
    G -- "是" --> I{"阶段 3：逐个替换目标成功？"}
    I -- "是" --> J["清理 .bak；服务返回成功"]
    I -- "否" --> K["逆序用 .bak 恢复已替换文件 / 删除新增文件；清理临时与备份；抛 DataAccessException（已回滚）"]
    K --> L["服务 catch RuntimeException：restore 内存快照并重新抛出"]
    F --> L
    H --> L
    L --> M["菜单捕获 LibraryException → 输出 [错误] 操作失败，数据未修改：..."]
```

该流程保证：无论失败发生在复制、替换还是 I/O 写入阶段，服务方法返回失败后，内存仓储与磁盘文件都保持操作前状态，不会出现“提示借阅成功但文件未保存”。`BorrowService` 的同时影响两文件的操作（借书、还书）提交 `[books.csv, borrow-records.csv]` 两个载荷；单文件操作只提交对应文件。

---

## 7. 数据持久化设计

### 7.1 文件布局与概念关系

数据目录默认为当前工作目录下 `data/`，可由 `--data-dir <目录>` 覆盖（相对路径基于当前工作目录解析）。目录在首次成功保存时由 `CsvFileTransaction` 通过 `Files.createDirectories` 自动创建。目录中固定三个文件，与领域对象一一对应：

| 文件 | 仓储实现 | 领域对象 | 主键 |
|---|---|---|---|
| `books.csv` | `CsvBookRepository` | `Book` | `book_id` |
| `readers.csv` | `CsvReaderRepository` | `Reader` | `reader_id` |
| `borrow-records.csv` | `CsvBorrowRecordRepository` | `BorrowRecord` | `record_id` |

概念关系：一位读者可有多条借阅记录，一本图书可对应多条借阅记录；借阅记录通过 `book_id`、`reader_id` 逻辑关联，不设外键约束，由 `LibraryIntegrityValidator` 在加载后校验引用存在性。

### 7.2 三张 CSV 模式与示例

所有文件均为 UTF-8（无 BOM）、`\n` 换行、首行为表头，除最后一行末尾换行外不写空行；数据行按主键升序写出。示例为示意数据（书名为虚构或公开书名，联系方式为虚构）：

**`books.csv`**

| 列 | 字段 | 类型 / 格式 | 可空 |
|---|---|---|---|
| 1 | `book_id` | `B` + 6 位数字 | 否 |
| 2 | `isbn` | 规范化 ISBN 或空 | 是 |
| 3 | `title` | 文本 1–100 | 否 |
| 4 | `author` | 文本 1–50 | 否 |
| 5 | `category` | 文本 1–30 | 否 |
| 6 | `total_copies` | 整数 1–9999 | 否 |
| 7 | `available_copies` | 整数 0–`total_copies` | 否 |
| 8 | `status` | `ACTIVE` / `DELETED` | 否 |

```csv
book_id,isbn,title,author,category,total_copies,available_copies,status
B000001,9787111111111,"数据结构与算法, 第2版",张三,计算机,3,2,ACTIVE
B000002,,明朝那些事儿,当年明月,历史,2,2,ACTIVE
```

**`readers.csv`**

| 列 | 字段 | 类型 / 格式 | 可空 |
|---|---|---|---|
| 1 | `reader_id` | `R` + 6 位数字 | 否 |
| 2 | `name` | 文本 1–50 | 否 |
| 3 | `phone` | 文本 5–20，至少 5 位数字 | 否 |
| 4 | `email` | 邮箱或空 | 是 |
| 5 | `status` | `ACTIVE` / `DELETED` | 否 |
| 6 | `registered_date` | `yyyy-MM-dd` | 否 |

```csv
reader_id,name,phone,email,status,registered_date
R000001,李四,138-0000-0001,lisi@example.com,ACTIVE,2026-01-01
R000002,王五,13900000002,,ACTIVE,2026-01-01
```

**`borrow-records.csv`**

| 列 | 字段 | 类型 / 格式 | 可空 |
|---|---|---|---|
| 1 | `record_id` | `BR` + 6 位数字 | 否 |
| 2 | `book_id` | `B` + 6 位数字 | 否 |
| 3 | `reader_id` | `R` + 6 位数字 | 否 |
| 4 | `borrowed_at` | `yyyy-MM-dd'T'HH:mm:ss` | 否 |
| 5 | `due_date` | `yyyy-MM-dd` | 否 |
| 6 | `returned_at` | `yyyy-MM-dd'T'HH:mm:ss` 或空 | 是 |
| 7 | `overdue_days` | 非负整数 | 否 |
| 8 | `fine` | 固定 2 位小数十进制数 | 否 |

```csv
record_id,book_id,reader_id,borrowed_at,due_date,returned_at,overdue_days,fine
BR000001,B000001,R000001,2026-01-01T09:00:00,2026-01-31,,0,0.00
BR000002,B000002,R000002,2026-01-01T10:00:00,2026-01-31,2026-02-02T11:30:00,2,1.00
```

上例满足全部不变量：`B000001` 总册数 3、未归还 1、可借 2；`B000002` 总册数 2、无未归还、可借 2；`BR000002` 逾期 `DAYS.between(2026-01-31, 2026-02-02) = 2`，罚款 `0.50 × 2 = 1.00`。

### 7.3 文本格式与 CSV 转义

| 项 | 规则 |
|---|---|
| 编码与换行 | UTF-8 无 BOM；写出统一 `\n`；每行末尾含换行 |
| 空值 | 可空字段（`isbn`、`email`、未归还的 `returned_at`）写空字符串 |
| 枚举 | 写 `ACTIVE`/`DELETED` 等 `name()`；读入用 `valueOf` |
| 日期时间 | 日期严格 `uuuu-MM-dd`（`DateTimeFormatter.ISO_LOCAL_DATE`）；时间严格 `uuuu-MM-dd'T'HH:mm:ss`（`ResolverStyle.STRICT`，不接受小数秒） |
| 金额 | `BigDecimal.setScale(2).toPlainString()`，固定两位小数如 `0.00`、`1.50` |
| 转义 | 字段含逗号、双引号、CR 或 LF 时用双引号包裹，内部双引号写成两个双引号；其余不加引号。例如 `数据结构与算法, 第2版` 写成 `"数据结构与算法, 第2版"`，`他说"你好"` 写成 `"他说""你好"""` |
| 解析严格性 | `CsvUtils.parse` 支持引号内逗号与换行（引号内 CRLF/CR 归一为 `\n`）；拒绝空行（`CSV 中不允许空行`）、未闭合引号、未加引号字段中间出现双引号、引号闭合后出现非逗号/换行字符；每条记录记录起始物理行号用于错误定位 |
| 表头 | 首行字段列表必须与期望表头**完全一致**（顺序、数量、名称），否则报 `数据文件表头不匹配：<文件> 第 1 行，期望 ...，实际 ...` |

### 7.4 启动加载与校验

1. `CsvUtils.readTable(file, expectedHeader)`：文件不存在或为 0 字节 → 视为空表返回空列表；路径为目录 → `DataAccessException`；读取失败 → `读取数据文件失败：<文件>（原因）`；空文件同上；解析后首行必须是表头，否则报错；只有表头的文件返回空数据行。
2. 每个 `Csv*Repository` 构造器立即遍历数据行：列数必须等于表头列数；主键重复报错（如 `存在重复图书编号：B000001`）；按列解析数字、日期、时间、枚举、`BigDecimal`，调用 `Book.restore`/`Reader.restore`/`BorrowRecord.restore` 做字段与记录内一致性校验（5.2–5.4 节）。行内任意 `RuntimeException` 被包装为 `DataAccessException("数据文件 " + filePath + " 第 " + lineNumber + " 行解析失败：" + e.getMessage(), e)`，保留原始 `cause`。
3. 三个文件全部加载成功后，`Main` 调用 `LibraryIntegrityValidator.validate(...)` 做跨文件校验：ISBN 唯一；记录引用的图书/读者存在；未归还记录只关联 `ACTIVE` 对象；同一读者对同一图书至多一条未归还记录；对 `ACTIVE` 图书校验 `availableCopies == totalCopies - 该图书未归还数`；对 `DELETED` 图书只校验 `availableCopies == 0`（未归还记录引用已删除对象已被拒绝，故其未归还数必为 0）。
4. 加载或校验任一失败：异常向上传到 `Main`，打印 `[启动失败] <消息>` 并以退出码 `1` 结束；不会启动菜单，不会写入或覆盖任何数据文件。

损坏数据处理汇总：

| 情形 | 行为 |
|---|---|
| 文件缺失 / 0 字节 / 仅表头 | 合法空数据（首次保存时创建或重写文件） |
| 表头缺失或不匹配、空行、引号语法错误 | `DataAccessException`，含文件路径与行号 |
| 列数错误、重复主键 | 行解析失败 `DataAccessException`，含行号 |
| 数字/日期/时间/枚举/金额格式错误 | 同上 |
| 字段约束不满足（如 ISBN 格式、库存为负） | 同上 |
| 未归还记录逾期天数/罚款非零、归还早于借出、逾期天数与日期不符 | 同上（`BorrowRecord` 构造校验） |
| 跨表不一致（重复 ISBN、悬空引用、未归还引用已删除对象、重复未归还、在架图书库存等式破坏、已删除图书可借册数非 0） | `LibraryIntegrityValidator` 抛出 `DataAccessException`，消息含相关编号 |

### 7.5 保存单元 `CsvFileTransaction`

```mermaid
flowchart LR
    P["payloads：目标路径 + 完整 CSV 文本"] --> S1["阶段 1：校验路径、建目录、写 <文件>.tmp"]
    S1 --> S2["阶段 2：已存在目标复制为 <文件>.bak"]
    S2 --> S3["阶段 3：逐个 replace(.tmp -> 目标)"]
    S3 --> OK["清理 .bak，提交成功"]
    S1 -. "失败" .-> C1["清理 .tmp，抛 DataAccessException（数据未修改）"]
    S2 -. "失败" .-> C2["清理 .tmp 与 .bak，抛 DataAccessException（数据未修改）"]
    S3 -. "失败" .-> C3["逆序恢复已替换文件（.bak 覆盖或删除新文件）；回滚成功则清理 .tmp/.bak 并抛已回滚异常；回滚失败保留 .bak 并报告未完全成功"]
```

实现细节：

- 路径统一 `toAbsolutePath().normalize()`；同一保存单元中目标路径重复、目标是目录、缺少父目录均视为失败；自动 `Files.createDirectories(parent)`。
- 临时文件与备份文件都位于目标同目录，命名为 `<文件名>.tmp`、`<文件名>.bak`。
- 每个 `StagedFile` 在写临时文件前登记到列表，随后用 `Files.writeString(..., StandardCharsets.UTF_8, CREATE, TRUNCATE_EXISTING, WRITE)` 写入并关闭；写入中途失败时已创建的 `.tmp` 也会被 `cleanupTemps` 清理，且不会触碰正式文件。
- 替换默认调用 `Files.move(temp, target, ATOMIC_MOVE, REPLACE_EXISTING)`；捕获 `AtomicMoveNotSupportedException` 时回退为 `Files.move(temp, target, REPLACE_EXISTING)`。该替换动作通过 `FileReplacer` 注入，测试可让第二个文件的替换抛 `IOException` 验证回滚。
- 阶段 3 失败时，按已替换列表逆序回滚：原来存在的文件用 `.bak` 复制回目标；原来不存在的文件（首次创建）直接删除。临时文件始终清理；回滚成功时清理 `.bak` 并抛出“保存数据失败，已回滚到操作前状态：...”的 `DataAccessException`；若回滚自身失败，则保留 `.bak` 供人工恢复，把回滚异常作为 suppressed 附加，并抛出“保存数据失败，且回滚未完全成功，请检查同目录 .bak 备份文件：...”。
- 提交成功只删除 `.bak`；`.tmp` 已被移动为正式文件。清理使用 `deleteQuietly`：删除失败时调用 `File.deleteOnExit()` 兜底，不影响已确定的主流程结果。
- 提交是单进程内语义，不提供跨进程并发控制。

### 7.6 服务层快照与恢复

| 服务方法 | 修改的仓储 | 提交的载荷 | 失败时恢复 |
|---|---|---|---|
| `BookService.addBook` / `updateBook` / `deleteBook` | `bookRepository` | `[books.csv]` | `bookRepository.restore(booksBefore)` |
| `ReaderService.registerReader` / `updateReader` / `deleteReader` | `readerRepository` | `[readers.csv]` | `readerRepository.restore(readersBefore)` |
| `BorrowService.borrowBook` | `bookRepository`、`recordRepository` | `[books.csv, borrow-records.csv]` | 恢复两个仓储快照 |
| `BorrowService.returnBook` / `returnBookForReader` | `bookRepository`、`recordRepository` | `[books.csv, borrow-records.csv]` | 恢复两个仓储快照 |

服务层在修改任何仓储前先 `snapshot()`；每个 `put` 与 `findAll` 都做深拷贝，因此快照不受后续修改影响。`commit` 抛出的 `DataAccessException`（或任何 `RuntimeException`）都会触发 `restore` 并原样重新抛出，由菜单统一展示 `[错误] 操作失败，数据未修改：<消息>`。`prepareWrite()` 总是基于当前内存全量渲染，因此恢复快照后内存与磁盘内容一致。

### 7.7 已知限制（持久化）

- 仅支持单进程访问，无文件锁；两个程序实例同时操作同一数据目录可能互相覆盖。
- 每次写操作重写整个文件，数据量大时写放大明显；课程规模（数百至数千条）下可接受。
- 临时文件/备份文件在提交期间短暂存在；若进程在替换过程中被强制终止，目录中可能残留 `.tmp`/`.bak`，系统下次启动不会自动基于 `.bak` 恢复，需要人工排查（不残留半截正式文件，因为替换是原子移动或整文件覆盖）。

---

## 8. 交互与异常设计

### 8.1 菜单结构

```text
主菜单（ConsoleApp）
├── 1. 管理员端（AdminMenu）
│   ├── 1. 图书管理
│   │   ├── 1. 新增图书   2. 图书列表   3. 查询图书   4. 修改图书   5. 删除图书   0. 返回
│   ├── 2. 读者管理
│   │   ├── 1. 注册读者   2. 读者列表   3. 查询读者   4. 修改读者   5. 删除读者   0. 返回
│   └── 3. 借阅管理
│       ├── 1. 办理借书   2. 办理还书   3. 借阅记录查询   0. 返回
├── 2. 读者端（输入读者编号，输入 0 返回；ReaderMenu）
│   ├── 1. 查询/浏览图书   2. 借书   3. 还书   4. 我的当前借阅   5. 我的历史记录   0. 返回主菜单
└── 0. 退出（输出“感谢使用，再见。”，退出码 0）
```

菜单循环特点：每层菜单通过 `input.readInt("请选择: ", min, max)` 读取并校验范围；进入操作子流程后，该子菜单循环用 `try { ... } catch (LibraryException e) { ViewFormatter.printError(io, e); }` 捕获预期异常并返回菜单，不会退出程序。读者端入口先调用 `readerService.getActiveReader(readerId)`，不存在或已删除时打印错误并返回主菜单；进入后显示 `欢迎，<姓名>（<readerId>）！`。

### 8.2 输入解析、EOF 与退出码

- 所有输入都通过 `ConsoleIO.readLine(prompt)` 按行读取，由包私有类 `InputReader` 统一 `trim()` 与解析，**不使用** `Scanner.nextInt()`，避免换行残留错位。
- `InputReader` 行为：

| 方法 | 行为 | 非法输入提示 |
|---|---|---|
| `readLine(prompt)` | 读一行并去首尾空格；返回 `null` 表示输入结束，抛出内部 `EndOfInputException` | — |
| `readNonBlank(prompt)` | 循环读取直到非空 | `输入不能为空，请重新输入。` |
| `readOptional(prompt)` | 读一行，可为空串 | — |
| `readInt(prompt, min, max)` | 循环读取闭区间整数 | `输入无效，请输入 min 到 max 之间的整数。` |
| `readOptionalInt(prompt, min, max)` | 空输入返回 `null`；否则校验区间 | `输入无效，请输入 min 到 max 之间的整数，或直接回车保持不变。` |
| `confirm(prompt)` | 仅 `y`/`Y`（忽略大小写）返回真，其余包括直接回车均为假 | — |

- EOF（`Ctrl+Z`/`Ctrl+D` 或脚本输入耗尽）：`ConsoleIO.readLine` 返回 `null` → `InputReader` 抛 `EndOfInputException` → 沿菜单调用栈传播到 `ConsoleApp.run` 的 `catch`，输出换行与 `输入已结束，系统退出。` 并返回 `0`。EOF 不被当作错误。
- 命令行参数：`Main.parseDataDir` 仅接受无参数（默认 `data/`）或恰好两个参数 `--data-dir <目录>`；目录为空、不是合法路径、或已存在但不是目录、或者参数个数/名称不符，均输出 `[参数错误] <消息>` 与用法两行：
  - `用法：java -jar target/library-management-system.jar [--data-dir <数据目录>]`
  - `不指定 --data-dir 时默认使用当前工作目录下的 data/ 目录。`
  并以退出码 `2` 结束。
- 退出码约定：

| 退出码 | 含义 | 产生位置 |
|---:|---|---|
| `0` | 正常选择退出，或输入结束（EOF） | `ConsoleApp.run()` |
| `1` | 启动/配置/数据文件致命错误，或未预期的 `RuntimeException` | `Main.run()` 的 `catch` |
| `2` | 命令行参数错误 | `Main.run()` 参数解析失败 |

### 8.3 删除确认与可选字段编辑语义

- **删除确认**：`AdminMenu.deleteBook` / `deleteReader` 先读取编号并通过 `bookService.getActiveBook` / `readerService.getActiveReader` 确认对象存在且有效（不存在/已删除在确认前就报错），再提示 `确认删除...？(y/N): `。仅 `y`/`Y` 继续调用服务层；其他输入或直接回车打印 `已取消。` 并返回，不调用删除方法。
- **修改语义**：修改图书与读者时，每项先显示当前值。文本字段“直接回车”表示保持不变；“`-`”在 ISBN、邮箱字段表示显式清空；整数字段（馆藏总册数）直接回车保持不变，非空时必须是 1–9999 的整数，否则重试。新增/注册时 ISBN 与邮箱的“直接回车跳过”由 UI 转成 `null` 传入服务层，模型统一规范化为 `null`。

| 操作 | 字段 | 空输入 | 输入 `-` | 其他输入 |
|---|---|---|---|---|
| 修改图书 | ISBN | 保持当前值 | 清空为 `null` | 作为新 ISBN 校验并检查唯一性 |
| 修改图书 | 书名/作者/分类 | 保持当前值 | 作为普通文本（会触发校验） | 新值 |
| 修改图书 | 馆藏总册数 | 保持当前值 | 校验失败后重试 | 1–9999 新值 |
| 修改读者 | 姓名/电话 | 保持当前值 | 作为普通文本（会触发校验） | 新值 |
| 修改读者 | 邮箱 | 保持当前值 | 清空为 `null` | 校验后作为新邮箱 |

### 8.4 异常体系与捕获位置

```mermaid
flowchart TD
    RT["RuntimeException（JDK 基类）"] --> LE["LibraryException（受控异常基类）"]
    LE --> VE["ValidationException（字段/输入校验）"]
    LE --> BE["BusinessException（业务状态冲突）"]
    LE --> DAE["DataAccessException（文件/配置/数据一致性）"]
    RT --> EOI["InputReader.EndOfInputException（内部 EOF 信号）"]
```

| 异常类 | 抛出位置（示例） | 含义与消息特征 |
|---|---|---|
| `ValidationException` | `ValidationUtils`（字段格式/长度/范围）；`Book`、`Reader`、`BorrowRecord` 构造与 `restore`；`BusinessRules` 紧凑构造器；`BookService.updateBook` 总册数范围 | 面向用户的中文原因，如 `书名不能为空`、`ISBN 格式不正确：...`；配置中的校验异常会被 `ConfigLoader` 包装为 `DataAccessException` |
| `BusinessException` | 服务层：`requireActiveBook/Reader`、ISBN 重复、总册数低于未归还数、删除受限、借书六步校验、还书校验；`IdGenerator` 编号上限 | 带编号/上限/库存等上下文的中文说明，如 `借阅失败：读者 R000001 当前未归还 5 本，已达到借阅上限 5 本` |
| `DataAccessException` | `CsvUtils`（语法/表头/读取）、三个 CSV 仓储（行解析）、`CsvFileTransaction`（保存/回滚）、`ConfigLoader`（配置读取与未知键/非法值）、`LibraryIntegrityValidator`（跨文件不一致） | 含文件路径、行号或相关编号，或保存单元失败说明；`cause` 保留底层异常 |
| `IllegalArgumentException` | 模型内部防御性检查（已删除对象上的操作、库存越界、重复归还等） | 视为编程错误；服务层已在前置校验中转为 `BusinessException`，正常交互不会直接暴露给用户 |
| `InputReader.EndOfInputException` | `InputReader` 读取到 `null` 行 | 内部 EOF 控制流，不是业务错误；`ConsoleApp` 捕获返回 `0` |

捕获策略：

- 菜单操作级：`AdminMenu` 的图书/读者/借阅子菜单与 `ReaderMenu.run` 在每个操作外捕获 `LibraryException`，交给 `ViewFormatter.printError`：
  - 若为 `DataAccessException`：输出 `[错误] 操作失败，数据未修改：<消息>`；
  - 其他受控异常：输出 `[错误] <消息>`。
- 读者端入口：`ConsoleApp.enterReaderMenu` 捕获 `getActiveReader` 抛出的 `LibraryException`，同样调用 `ViewFormatter.printError`，随后返回主菜单。
- 服务层内部：每个写方法用 `catch (RuntimeException e)` 恢复已保存的内存快照后 `throw e`，不吞异常、不改变异常类型。
- 最外层：`Main.run` 捕获 `LibraryException` 输出 `[启动失败] <消息>` 返回 `1`；捕获其他 `RuntimeException` 输出 `[系统错误] 系统发生未预期错误，程序终止。` 返回 `1`。用户永远看不到堆栈。

### 8.5 表格与状态展示

- `TableFormatter.format(headers, rows)` 生成 ASCII 表格：表头上方与下方各一条 `+---+` 分隔线（第二条分隔线独占一行），数据行依次在其后；列宽按终端显示宽度计算（CJK 全角字符按 2 列，组合字符按 0 列，其余按 1 列），不足补空格右对齐；无末尾换行；行列数不一致抛 `IllegalArgumentException`。
- `ViewFormatter` 负责三类表格：
  - 图书：`图书编号, ISBN, 书名, 作者, 分类, 馆藏总数, 可借册数, 状态`；无 ISBN 显示 `-`，状态显示中文名（`在架`/`已删除`，列表默认只含在架）。
  - 读者：`读者编号, 姓名, 电话, 邮箱, 状态, 注册日期`；无邮箱显示 `-`。
  - 借阅记录：`记录编号, 图书编号, 图书名称, 读者编号, 读者姓名, 借出时间, 应还日期, 状态, 归还时间, 逾期天数, 罚款(元)`；时间显示为 `yyyy-MM-dd HH:mm:ss`；未归还时归还时间与罚款显示 `-`，逾期天数按 `today` 动态计算；状态为 `BorrowStatus.getDisplayName()`；图书/读者已删除仍能解析出名称，异常缺失时显示 `(未知图书)` / `(未知读者)`。
- 空列表提示：图书列表 `暂无图书数据。`，查询无结果 `未找到符合条件的图书。`；读者列表 `暂无读者数据。`，查询无结果 `未找到符合条件的读者。`；借阅记录查询无结果 `未找到符合条件的借阅记录。`；读者当前借阅为空 `你当前没有未归还的图书。`（还书入口为 `你当前没有未归还的图书，无需还书。`）；历史为空 `你还没有借阅历史记录。`。
- 成功提示统一以 `[成功]` 开头，例如 `[成功] 图书已新增，编号：B000001`、`[成功] 借阅成功！记录编号：BR000001，借出时间：...，应还日期：...`、`[成功] 归还成功！记录编号：...，归还时间：...，逾期天数：...，罚款：... 元`。

---

## 9. 关键设计决策与权衡

### 9.1 CSV 而不是数据库或 JSON

课程规范禁止数据库与第三方库，且要求可直接检查数据文件。纯 JDK 实现 RFC 4180 CSV 读写（`CsvUtils`）比 JSON 更易用表格软件查看，也避免实现 JSON 解析器；三张表的列固定、类型简单，自研解析器约 250 行且可逐行定位错误。代价是没有索引、事务与并发控制，通过整文件重写与保存单元回滚在应用层补齐。

### 9.2 逻辑删除而非物理删除

借阅记录需要在图书或读者被删除后仍能展示名称并保留历史追溯；物理删除会破坏引用或迫使级联删除历史。逻辑删除用 `status=DELETED` 标记，ISBN 与编号继续占用（编号永不复用、ISBN 全库唯一），图书删除时把 `availableCopies` 置 0 防止被借出；查询默认过滤已删除对象，但历史记录可通过 `find*IncludingDeleted` 解析名称。

### 9.3 借阅状态派生而非存储

`BorrowStatus` 依赖“当天日期”，若写入文件，跨天不重启就会过期，还需要后台任务刷新；派生方式在查询时用 `statusOn(today)` 实时计算，永远与当前日期一致。代价是筛选需要线性遍历并计算状态，在课程规模下可忽略。`overdueDays`/`fine` 对未归还记录同样动态展示，只在归还时固化，避免因配置变化或日期推进反复改写文件。

### 9.4 `BigDecimal` 而不是 `double`

二进制浮点无法精确表示 `0.50` 等十进制金额，多次运算会产生 `0.1 + 0.2 != 0.3` 类误差，罚款对账不可接受。`BigDecimal` 用十进制表示，项目统一显式 `setScale(2, ...)`：配置规范化用 `UNNECESSARY`，归还计算用 `HALF_UP`，CSV 写出 `toPlainString()`；测试断言用 `compareTo` 或统一 scale。

### 9.5 注入 `Clock`

业务代码禁止直接调用 `LocalDate.now()`/`LocalDateTime.now()` 无参版本。`BorrowService`、`ReaderService`、`ConsoleApp` 从构造器获得 `Clock`；生产使用 `Clock.systemDefaultZone()`，测试使用 `MutableClock` 推进日期，精确锁定“到期日前/当天/次日/逾期多天/配置变更不回溯”等边界，无需 `Thread.sleep` 或修改系统时间。

### 9.6 不设密码与权限认证

规范明确范围外。管理员端与读者端只是流程模拟：读者端输入编号即进入，读者操作的归属限制由服务层校验（如 `returnBookForReader`），而不是安全机制；文档不宣称具备安全性。这样可以把课程重点放在 OOP、业务规则与持久化上。

### 9.7 不实现罚款支付与减免

`fine` 是归还时形成的记录值，用于展示与追溯；没有支付状态、余额或退款。避免引入题目未要求的账务模型，也保证归还流程一次写入、无须二次状态机。

### 9.8 性能、空间与开发效率分析

| 维度 | 当前实现 | 复杂度 / 代价 | 为何可接受 |
|---|---|---|---|
| 按 ID 查找 | 仓储内部 `LinkedHashMap<String, Entity>`，`findById` 直接 `get` | 平均 `O(1)` | 单机内存集合，键为主键字符串 |
| 生成下一个 ID | `IdGenerator` 遍历同类型全部编号 | `O(n)` | 新增操作本身就要重写整文件，遍历可忽略 |
| 查询筛选 | `findAll()` 复制并排序后线性过滤 | `O(n log n)` 排序（实际仓储已按 ID 升序，复制后再次排序） | 课程数据量小；保证结果顺序确定 |
| 借书校验 | 遍历全部借阅记录检查重复与逾期 | `O(m)` | 单用户交互，响应即时 |
| 写入 | 每次写操作整文件渲染 + 写临时文件 + 备份 + 替换 | 单文件 `O(n)`；借还书两文件 `2 × O(n)` | 文件为 KB 级；换取崩溃/失败可回滚与数据可读 |
| 空间 | 内存中三份实体副本集合 + 快照；磁盘 CSV | 内存 `O(n)`；磁盘接近原始数据 | 无索引与缓存中间件，占用小 |
| 开发效率 | 零第三方依赖、纯 JDK、无框架配置；测试可直接构造真实 CSV 仓储与内存 IO | 样板代码略多，但可读、可调试 | 符合课程规模与教学目的 |

### 9.9 对评分规则的支撑

- **程序编写风格（15 分）**：统一命名、4 空格缩进、公共 API Javadoc、中文解释性注释、原创纯 JDK 实现；无调试代码与过期注释。
- **设计方案（15 分）**：分层与包结构、领域封装、构造器注入、可注入时钟、`FileCommitCoordinator` 抽象、CSV 原子替换与回滚、测试接缝（`FileReplacer`、`ConsoleIO`、`MutableClock`）。
- **程序稳定性（20 分）**：三层校验（输入解析、业务校验、启动数据校验）、受控异常、中文提示、失败回滚、无堆栈外泄、EOF 正常退出。
- **编译与使用说明**：`README.md`、`docs/design.md`、`docs/defense-guide.md`、`docs/demo-data/`、`pom.xml`、`config/library.properties`、命令行参数与退出码（见第 11 章）。

---

## 10. 实现映射

### 10.1 包与类职责清单

**`com.library`**

| 类 | 职责 |
|---|---|
| `Main` | 唯一组合根：`parseDataDir`、加载配置、创建仓储并做一致性校验、创建服务与 `ConsoleApp`、映射退出码；`run(...)` 包私有可注入版本供测试 |

**`com.library.config`**

| 类 | 职责 |
|---|---|
| `BusinessRules` | `record`，字段 `maxActiveLoans`、`loanPeriodDays`、`dailyFineRate`；默认值常量与 `defaults()`；紧凑构造器校验范围并统一金额为 2 位小数 |
| `ConfigLoader` | `load(Path)`：缺失文件用默认值；读取 UTF-8 属性；拒绝未知键；逐项解析整数与十进制数；将 `ValidationException` 包装为 `DataAccessException` |

**`com.library.model`**

| 类 | 职责 |
|---|---|
| `Book` | 图书实体、库存不变量、`updateInfo`/`borrowCopy`/`returnCopy`/`markDeleted`/`copy`/`restore` |
| `Reader` | 读者实体、`updateContact`/`markDeleted`/`copy`/`restore` |
| `BorrowRecord` | 借阅记录实体、`markReturned`（计算并固化逾期与罚款）、`statusOn`/`overdueDaysOn`/`isOverdue`/`copy`/`restore` |
| `BookStatus` / `ReaderStatus` / `BorrowStatus` | 枚举与中文 `displayName` |
| `BookSearchCriteria` / `ReaderSearchCriteria` | 不可变查询条件，构造时规范化为空串/去空格 |

**`com.library.repository`**

| 类 / 接口 | 职责 |
|---|---|
| `BookRepository` / `ReaderRepository` / `BorrowRecordRepository` | 仓储接口：`findAll`、`findById`、`nextId`、`put`、`snapshot`、`restore`、`prepareWrite` |
| `CsvBookRepository` / `CsvReaderRepository` / `CsvBorrowRecordRepository` | CSV 实现：构造时加载与单表校验、`LinkedHashMap` 存储、按 ID 排序输出、`prepareWrite` 渲染 |
| `CsvUtils` | RFC 4180 风格解析与转义、表头校验、日期/时间格式化器常量、`CsvRow(lineNumber, fields)` |
| `FileCommitCoordinator` | 多文件保存单元接口 `commit(List<CsvFilePayload>)` |
| `CsvFileTransaction` | 保存单元实现：临时文件、备份、原子替换（含回退）、逆序回滚、清理；包私有 `FileReplacer` 测试接缝 |
| `CsvFilePayload` | `record(Path path, String content)`，目标路径与完整 UTF-8 CSV 文本 |

**`com.library.service`**

| 类 | 职责 |
|---|---|
| `BookService` | 图书新增/修改/删除/查询、ISBN 唯一、总册数约束、快照回滚 |
| `ReaderService` | 读者注册/修改/删除/查询、注册日期取时钟、快照回滚 |
| `BorrowService` | 借书/还书/读者归还/记录查询/当前借阅/历史记录、双仓储快照回滚 |
| `LibraryIntegrityValidator` | 启动阶段跨文件一致性校验（静态 `validate`） |

**`com.library.ui`**

| 类 | 职责 |
|---|---|
| `ConsoleApp` | 主菜单循环、进入管理员/读者端、捕获 EOF 返回 0 |
| `AdminMenu` | 管理员菜单树：图书、读者、借阅三组子菜单与输入收集 |
| `ReaderMenu` | 读者菜单树：查询、借书、还书、当前借阅、历史 |
| `ConsoleIO` / `StreamConsoleIO` | 输入输出抽象与基于 `BufferedReader`/`PrintWriter` 的实现；`standard()` 绑定标准流 |
| `InputReader` | 包私有输入解析：去空格、必填重试、区间整数、可选整数、确认、`EndOfInputException` |
| `ViewFormatter` | 业务对象到中文表格文本、错误输出、日期时间显示格式 |
| `TableFormatter` | 包私有 ASCII 表格与显示宽度计算 |

**`com.library.exception` / `com.library.util`**

| 类 | 职责 |
|---|---|
| `LibraryException` 及子类 `ValidationException`、`BusinessException`、`DataAccessException` | 受控异常体系，均继承 `RuntimeException`，支持保留 `cause` |
| `ValidationUtils` | `requireText`、`normalizeIsbn`、`normalizePhone`、`normalizeEmail`、`requireIntInRange`、`requireId` |
| `IdGenerator` | `nextId(prefix, existingIds, entityName)`，格式 `前缀 + %06d`，上限 999999 |

### 10.2 关键公共方法（实际名称）

| 所属类 | 方法 |
|---|---|
| `BookService` | `listActiveBooks()`、`searchBooks(BookSearchCriteria)`、`getActiveBook(String)`、`findBookIncludingDeleted(String)`、`addBook(String, String, String, String, int)`、`updateBook(String, String, String, String, String, int)`、`deleteBook(String)` |
| `ReaderService` | `registerReader(String, String, String)`、`updateReader(String, String, String, String)`、`deleteReader(String)`、`getActiveReader(String)`、`findReaderIncludingDeleted(String)`、`listActiveReaders()`、`searchReaders(ReaderSearchCriteria)` |
| `BorrowService` | `borrowBook(String, String)`、`returnBook(String)`、`returnBookForReader(String, String)`、`listAllRecords()`、`searchRecords(String, String, BorrowStatus)`、`listCurrentLoans(String)`、`listReaderHistory(String)` |
| `BusinessRules` | `defaults()`；访问器 `maxActiveLoans()`、`loanPeriodDays()`、`dailyFineRate()` |
| `ConfigLoader` | `load(Path)`；常量 `KEY_MAX_ACTIVE`、`KEY_LOAN_PERIOD`、`KEY_DAILY_FINE` |
| `LibraryIntegrityValidator` | `validate(BookRepository, ReaderRepository, BorrowRecordRepository)` |
| `Book` / `Reader` | `restore(...)`、`isActive()`、`copy()`；`Book.updateInfo/borrowCopy/returnCopy/markDeleted`；`Reader.updateContact/markDeleted` |
| `BorrowRecord` | `restore(...)`、`markReturned(LocalDateTime, BigDecimal)`、`isOverdue(LocalDate)`、`statusOn(LocalDate)`、`overdueDaysOn(LocalDate)`、`isReturned()`、`copy()` |
| `CsvFileTransaction` | `commit(List<CsvFilePayload>)`；默认构造器；包私有 `CsvFileTransaction(FileReplacer)` |
| `CsvUtils` | `readTable(Path, List<String>)`、`render(List<String>, List<List<String>>)`、`escape(String)`；常量 `DATE_FORMATTER`、`DATE_TIME_FORMATTER` |
| `Main` | `main(String[])`；包私有 `run(String[], Clock, ConsoleIO, Path)` |
| `ConsoleApp` | `run()`；`ViewFormatter` 的 `formatBooks`/`formatReaders`/`formatRecords`/`printError`/`formatDateTime` |

### 10.3 `Main` 如何把一切接起来（回顾）

`main` → `run(args, Clock.systemDefaultZone(), StreamConsoleIO.standard(), config/library.properties)`：解析 `--data-dir`（默认 `data`）→ `ConfigLoader.load` 得 `BusinessRules` → 三个 `Csv*Repository` 各自加载与行级校验 → `LibraryIntegrityValidator.validate` → 创建 `CsvFileTransaction` → 用构造器注入创建 `BookService`、`ReaderService`、`BorrowService` → 创建 `ConsoleApp(bookService, readerService, borrowService, io, clock)` 并 `run()` → 根据返回值或异常映射退出码 `0/1/2`。

### 10.4 一次“新增图书”请求从输入到 CSV 的完整走查

1. 启动后 `ConsoleApp.run()` 显示主菜单，`input.readInt("请选择: ", 0, 2)` 读到 `1`，创建并运行 `AdminMenu.run()`；管理员在管理员菜单选 `1` 进入 `runBookMenu()`，再选 `1` 进入 `addBook()`。
2. `addBook()` 依次提示：ISBN（`readOptional`，可空）、书名/作者/分类（`readNonBlank`，空输入重试）、馆藏总册数（`readInt(..., 1, 9999)`）。可选 ISBN 经 `emptyToNull` 转为 `null` 或原字符串。
3. 调用 `bookService.addBook(isbn, title, author, category, totalCopies)`：先 `bookRepository.snapshot()` 保存内存快照。
4. `bookRepository.nextId()` → `IdGenerator.nextId("B", books.keySet(), "图书")`，空库得到 `B000001`；若最大值已达 999999 抛 `BusinessException`，被快照恢复后重新抛出。
5. `new Book(bookId, isbn, title, author, category, totalCopies)` 内：`requireId` 校验编号；`normalizeIsbn` 去空格/连字符/转大写并校验 10 或 13 位；`requireText` 校验书名/作者/分类；`requireIntInRange` 校验总册数；初始化 `availableCopies = totalCopies`、`status = ACTIVE`。
6. `ensureUniqueIsbn(book.getIsbn(), null)` 查询 `bookRepository.findAll()`（含已删除），若 ISBN 非空且被任意图书占用则抛 `BusinessException("ISBN 已存在：...")`。
7. `bookRepository.put(book)` 以副本写入内存 `LinkedHashMap`。
8. `bookRepository.prepareWrite()`：`findAll()` 按 `bookId` 排序，逐行把可空 ISBN 转空串、枚举转 `name()`，用 `CsvUtils.render` 渲染完整 `books.csv` 文本（表头 + `\n` 换行），包装为 `CsvFilePayload`（绝对路径）。
9. `commitCoordinator.commit(List.of(payload))` → `CsvFileTransaction`：确保 `data/`（或 `--data-dir`）目录存在 → 写 `books.csv.tmp` → 若 `books.csv` 已存在复制为 `books.csv.bak` → `FileReplacer` 原子移动（不支持时回退普通替换）把 `.tmp` 替换为 `books.csv` → 删除 `.bak`。
10. 成功返回 `book.copy()`，`addBook()` 输出 `[成功] 图书已新增，编号：B000001`，回到图书管理菜单等待下一次选择。
11. 任一步抛出异常：`addBook` 的 `catch (RuntimeException)` 执行 `bookRepository.restore(booksBefore)` 后重新抛出；`runBookMenu` 捕获 `LibraryException`，由 `ViewFormatter.printError` 输出 `[错误] ...`（保存类异常带 `操作失败，数据未修改：` 前缀）并留在当前菜单；磁盘由 `CsvFileTransaction` 保证未改变。

---

## 11. 测试、构建与运行

### 11.1 测试策略、测试套件与验证结果

- 使用 JUnit 5（`junit-jupiter`，`test` 作用域），测试位于 `src/test/java/com/library` 对应包下；每个测试独立、可重复：数据目录用 `@TempDir`，时间使用固定或可推进时钟，不依赖真实日期、真实 `data/`、网络或执行顺序。
- 测试套件共 **18 个测试类 + 2 个夹具类 = 20 个 Java 文件**，合计 **141 个测试方法**：

| 包 / 测试类 | 测试数 | 关注范围 |
|---|---:|---|
| `com.library.config.ConfigLoaderTest` | 8 | 默认值、逐项覆盖、未知键与非法值、目录路径错误 |
| `com.library.model.BookTest` | 12 | 图书字段校验、ISBN 规范化、库存不变量、修改/删除行为 |
| `com.library.model.BorrowRecordTest` | 11 | 记录字段组合校验、状态与逾期天数派生、罚款计算与舍入、归还固化 |
| `com.library.model.ReaderTest` | 8 | 读者字段校验与规范化、修改与逻辑删除 |
| `com.library.repository.CsvUtilsTest` | 8 | CSV 解析/渲染、引号转义、表头与语法错误 |
| `com.library.repository.CsvBookRepositoryTest` | 8 | 图书表加载、往返、损坏数据与主键重复 |
| `com.library.repository.CsvReaderRepositoryTest` | 5 | 读者表加载、往返与损坏数据 |
| `com.library.repository.CsvBorrowRecordRepositoryTest` | 6 | 借阅记录表加载、往返、金额与时间解析一致性 |
| `com.library.repository.CsvFileTransactionTest` | 7 | 保存单元、临时/备份清理、注入替换失败回滚、暂存失败不改原文件 |
| `com.library.service.BookServiceTest` | 11 | 图书新增/修改/删除/查询、ISBN 唯一、保存失败回滚、删除后重载 |
| `com.library.service.ReaderServiceTest` | 8 | 读者注册/修改/删除/查询、保存失败回滚、删除后重载 |
| `com.library.service.BorrowServiceTest` | 14 | 借书六步校验、上限与逾期停借、还书、越权归还、配置变更语义、双仓储回滚 |
| `com.library.service.LibraryIntegrityValidatorTest` | 6 | ISBN 唯一、悬空引用、未归还引用已删除对象、重复未归还、库存等式与已删除图书可借为 0 |
| `com.library.ui.ConsoleAppTest` | 14 | 非法输入、空必填重试、确认分支、`-` 清空、EOF、读者端流程、保存失败提示 |
| `com.library.ui.TableFormatterTest` | 3 | 表格格式（含表头下分隔线独占一行）与中文显示宽度 |
| `com.library.util.IdGeneratorTest` | 4 | 编号递增、最大后缀、上限报错 |
| `com.library.MainTest` | 7 | 命令行参数与退出码、配置/数据损坏启动失败、跨文件不一致启动失败 |
| `com.library.EndToEndTest` | 1 | 通过 `Main` 完成“管理员录入 → 借书 → 推进时钟 → 读者逾期归还 → 重启查询”的完整流程 |
| `com.library.support.TestFixture` / `MutableClock` | —（夹具） | `TestFixture` 组装真实 CSV 仓储、服务、`BusinessRules`、`CsvFileTransaction` 与 `MutableClock`，提供 `create(...)`、`reload(...)`（模拟重启加载）及便捷方法；`MutableClock` 继承 `java.time.Clock`，支持 `set`、`plusDays`、`plusHours` |

- 测试命名约定：`should预期结果_when条件`（如 `shouldRejectBorrow_whenReaderHasOverdueLoan`）；断言验证结果状态、异常类型/关键信息以及重新加载后的持久化副作用。涉及文件写入的测试使用 `reload` 或重新构造仓储验证“重启恢复”。
- 已执行验证（2026-12-29）：`mvn clean test` → Tests run: 141, Failures: 0, Errors: 0, Skipped: 0；`mvn clean package` → BUILD SUCCESS，生成 `target/library-management-system.jar`；将 `docs/demo-data/` 复制到运行目录后以 JAR 启动冒烟成功。

覆盖范围汇总（对应规范 10.2）：

| 范围 | 覆盖场景 | 主要被测类 |
|---|---|---|
| 模型与计算 | 字段校验与规范化；`availableCopies` 不变量；`BorrowStatus` 在到期日前/当天/次日/归还后的派生；逾期天数与罚款、舍入、0 值；恢复时非法组合被拒 | `Book`、`Reader`、`BorrowRecord`、`ValidationUtils`、`BusinessRules` |
| 图书管理 | 新增与默认库存；重复 ISBN（含已删除图书）；修改总数不低于未归还数；有未归还记录拒绝删除；逻辑删除后不可借/不可改/查询隐藏；多条件查询与排序 | `BookService`、`Book`、`CsvBookRepository`、`LibraryIntegrityValidator` |
| 读者管理 | 注册字段规范化（空邮箱、电话格式）；修改/删除已删除对象被拒；有未归还记录拒绝删除；关键词查询 | `ReaderService`、`Reader`、`CsvReaderRepository` |
| 借阅流程 | 正常借书库存减一；无效/已删除读者或图书；库存为 0；上限边界（第 5 本成功、第 6 本失败）；同读者重复借同书；存在逾期记录停借；正常还书库存加一；重复归还；不存在记录；读者归还他人记录被拒 | `BorrowService`、`Book`、`BorrowRecord` |
| 逾期与配置 | 到期日当天无罚款；逾期 1 天/多天罚款；借阅上限在借书时校验；借阅期限变更不影响已有记录 `dueDate`；罚款按归还时生效费率计算并固化；归还后配置再变不重算；`BorrowStatus` 实时派生（随 `MutableClock` 推进变化） | `BorrowService`、`BorrowRecord`、`ConfigLoader`、`BusinessRules` |
| 持久化 | 三表往返与重启恢复；中文、逗号、双引号字段转义；空可选字段；缺失/仅表头文件；损坏表头/列数/数字/日期/枚举；重复 ID；库存等式破坏；未归还引用已删除对象；保存失败时正式文件不被破坏且内存/磁盘回滚；临时/备份文件清理 | `CsvUtils`、三个 `Csv*Repository`、`CsvFileTransaction`、`LibraryIntegrityValidator` |
| 配置加载 | 无文件用默认值；逐项覆盖；未知键、非数字、越界值、负数罚款、超过 2 位小数报错 | `ConfigLoader`、`BusinessRules` |
| 交互层 | 非法菜单与非数字输入不退出；空必填项重试；删除确认 y/N 分支；`-` 清空可选字段；EOF 正常退出返回 0；脚本化完整借还流程；保存失败提示；命令行参数错误返回 2 | `ConsoleApp`、`AdminMenu`、`ReaderMenu`、`InputReader`、`StreamConsoleIO`、`Main.run`、`TableFormatter` |
| 端到端 | 新增图书 → 注册读者 → 借书 → 查询库存与记录 → 时钟推进到逾期 → 还书产生罚款 → 重建应用到同一数据目录验证状态完全恢复 | 全部服务/仓储 + `TestFixture.reload` + `EndToEndTest` |

### 11.2 环境要求与 Maven 命令

环境：JDK 17、Maven 3.9+，源文件与配置均为 UTF-8。打包产物为 `target/library-management-system.jar`（`finalName=library-management-system`，入口 `com.library.Main`）。

```bash
mvn clean compile                         # 编译主代码
mvn clean test                            # 运行全部 JUnit 5 测试
mvn clean package                         # 测试并打包可执行 JAR
mvn -Dtest=BookServiceTest test           # 运行单个测试类（示例）
```

### 11.3 运行与命令行参数

```bash
java -jar target/library-management-system.jar
java -jar target/library-management-system.jar --data-dir docs/demo-data   # 演示源目录：只读查看/启动校验，勿在此办理写操作
```

- 只支持一个可选参数 `--data-dir <目录>`；缺值、未知参数或多余参数输出 `[参数错误] ...` 与用法并以退出码 `2` 结束。
- 相对路径相对于**当前工作目录**解析；默认数据目录 `data/`，默认配置文件固定为 `config/library.properties`（缺失时使用内置默认值）。
- 配置与数据文件致命错误以退出码 `1` 结束并打印 `[启动失败] ...`；正常退出或 EOF 退出码 `0`。
- `docs/demo-data/` 是只读的演示源文件：不要直接在其上办理借书、还书、新增/删除等写操作，否则会修改示例 CSV。实际演示或答辩前先复制到 `data/`（或其他运行目录），再启动程序（见 11.6 与 README 第 7 节）。

### 11.4 业务规则配置

`config/library.properties` 为可选的 UTF-8 属性文件；文件缺失时 `ConfigLoader` 返回 `BusinessRules.defaults()`，存在时逐项覆盖，未写的键使用默认值。具体规则以 `BusinessRules` 为准，`ConfigLoader` 拒绝未知键、非数字、超范围值，并把校验错误包装为 `DataAccessException` 使启动失败（退出码 `1`）。

| 配置键 | 默认值 | 合法范围 | 含义 |
|---|---:|---|---|
| `borrow.max-active` | `5` | 整数 1–100 | 每位读者最多同时未归还的图书数量 |
| `loan.period-days` | `30` | 整数 1–365 | 借阅期限（自然日） |
| `fine.daily-rate` | `0.50` | 不小于 0 的十进制数，最多 2 位小数（规范化为 2 位） | 每逾期 1 天罚款（元） |

配置变更的生效范围：`borrow.max-active` 在每次借书时按当时配置校验；`loan.period-days` 只影响之后新借阅的应还日期，已生成记录的 `dueDate` 不变；`fine.daily-rate` 在归还时按当时生效的配置计算罚款并固化，已归还记录的 `overdueDays`、`fine` 永不重算（当前 CSV 表头不保存费率快照）。代码中的默认常量位于 `BusinessRules.DEFAULT_*`，业务代码不硬编码 `5`、`30`、`0.50`。

### 11.5 退出码

| 退出码 | 场景 | 输出前缀 |
|---:|---|---|
| `0` | 主菜单选择退出（`感谢使用，再见。`）或 EOF（`输入已结束，系统退出。`） | — |
| `1` | 启动、配置、数据文件错误；最外层未预期的 `RuntimeException` | `[启动失败]` / `[系统错误]` |
| `2` | 命令行参数错误 | `[参数错误]` + 两行用法 |

### 11.6 演示数据与演示步骤

`docs/demo-data/` 提供一组可通过启动一致性校验的虚构示例数据（5 本图书、3 位读者、4 条借阅记录），已用于 JAR 冒烟验证。该目录与运行时 `data/` 分离，`data/` 不提交。

| 数据 | 内容摘要 |
|---|---|
| 图书（5 本） | `B000001`《Java核心技术 卷I》ACTIVE，总数 3、可借 2；`B000002`《红楼梦》ACTIVE，总数 2、可借 1；`B000003`《百年孤独》ACTIVE，总数 1、可借 1；`B000004`《C语言程序设计：现代方法（第2版）》ACTIVE，总数 2、可借 2；`B000005`《算法导论, 第3版》DELETED（含逗号转义），总数 1、可借 0 |
| 读者（3 位） | `R000001` 张三 ACTIVE；`R000002` 李四 ACTIVE（邮箱为空）；`R000003` 王五 DELETED |
| 借阅记录（4 条） | `BR000001`：`B000001`/`R000001`，借出 `2026-11-20T10:00:00`，应还 `2026-12-20`，未归还（逾期记录）；`BR000002`：`B000002`/`R000002`，借出 `2026-12-25T09:30:00`，应还 `2027-01-24`，未归还（借阅中）；`BR000003`：`B000003`/`R000003`，已归还 `2026-12-03T11:00:00`，逾期 2 天、罚款 1.00；`BR000004`：`B000005`/`R000001`，已归还 `2026-10-02T09:00:00`，逾期 1 天、罚款 0.50 |

**不要在 `docs/demo-data/` 上直接办理业务**（写操作会修改示例文件）。先复制到运行目录再启动：

```powershell
# PowerShell（如已有旧 data/ 且不再需要，请先自行备份或清理）
New-Item -ItemType Directory -Force data | Out-Null
Copy-Item docs\demo-data\*.csv data\
java -jar target\library-management-system.jar
```

```bash
# Linux / macOS
mkdir -p data
cp docs/demo-data/*.csv data/
java -jar target/library-management-system.jar
```

另可通过只读方式启动校验演示源：`java -jar target/library-management-system.jar --data-dir docs/demo-data`（不要在此目录上办理写操作）。以 2026-12-29 为例，`BR000001` 展示为“逾期未还”且动态逾期 9 天，`BR000002` 为“借阅中”；`BR000003` 的历史记录仍可显示已删除读者王五及《百年孤独》，`BR000004` 的历史记录仍可显示已删除图书《算法导论, 第3版》及读者张三。完整演示脚本与预期现象见 `README.md` 第 7 节。

---

## 12. 局限、改进与追踪

### 12.1 已知限制

1. **单进程、无并发控制**：无文件锁或版本检查，两个进程同时写同一数据目录可能互相覆盖；`CsvFileTransaction` 只保证单进程内的保存单元语义（README 也提醒不要同时启动多个实例）。
2. **整文件重写**：每次写操作重写整个 CSV，数据量大时 `O(n)` 写放大；没有分页，列表查询与展示一次加载全部记录。
3. **崩溃恢复有限**：进程在替换阶段被强杀可能残留 `.tmp`/`.bak`，没有启动时自动恢复或清理旧临时文件的逻辑。
4. **配置只在启动加载**：运行中修改 `library.properties` 需重启生效。
5. **终端宽度与表格显示为启发式**：`TableFormatter` 用码点区间估算 CJK 宽度；终端过窄时表格可能自动换行影响对齐（README 建议终端宽度不少于 160 列或最大化窗口）。
6. **无认证与支付**：按范围约定不实现，不能视为安全系统或完整借阅账务系统。
7. **小范围规范差异**：`IdGenerator` 位于 `util` 包但承担了编号格式这一领域约定（规范将 `util` 描述为与业务无关的通用工具）；`normalizeIsbn` 额外把末位 `x` 统一转为大写 `X`。
8. **历史罚款不保存费率快照**：CSV 表头不记录借阅时费率，`fine.daily-rate` 在归还时按当时生效配置计算并固化；已归还记录的 `overdueDays`、`fine` 永不重算，但无法按更早的费率追溯历史未归还借阅（如需固定旧费率属于后续扩展）。

后续可改进方向：增加数据目录锁或单实例判断；为崩溃残留的 `.tmp`/`.bak` 提供启动检测或恢复命令；列表分页与查询索引；按需拆分 `util` 中的编号生成逻辑；如确需按借阅时费率固定历史罚款，可在 CSV 中增加费率快照列（需同步升级格式与规范）；在保持零第三方依赖的前提下继续扩充交互脚本与端到端测试。

### 12.2 需求追踪表

| PDF 要求 / 评分关注点 | 需求编号 | 主要实现类 / 方法 | 测试关注点 | 文档章节 |
|---|---|---|---|---|
| 图书新增、删除、修改、按条件查询 | FR-01 ~ FR-04 | `Book`、`BookService`（`addBook`/`updateBook`/`deleteBook`/`searchBooks`）、`CsvBookRepository`、`AdminMenu` | 图书管理矩阵：ISBN 唯一（含已删除）、总数约束、删除限制、逻辑删除后行为、组合查询与排序 | 5.2、6.3、10.4 |
| 读者注册、删除、查询、限制借书数量 | FR-05 ~ FR-08、FR-09 | `Reader`、`ReaderService`、`BorrowService.borrowBook`、`BusinessRules.maxActiveLoans` | 注册规范化、已删除对象操作被拒、删除限制、借阅上限边界（第 5 本成功、第 6 本失败） | 5.3、6.1、6.4 |
| 借书、还书、逾期处理、库存更新 | FR-09 ~ FR-11 | `BorrowRecord`、`BorrowService`（`borrowBook`/`returnBook`/`returnBookForReader`）、`Book.borrowCopy/returnCopy`、注入 `Clock` | 六步校验、重复借阅、逾期停借、到期日/次日/多天罚款、重复归还、越权归还、库存同步 | 5.4、6.1、6.2 |
| 图书、读者、借阅记录文件保存与加载 | FR-14、FR-13、NFR-01 | 三个 `Csv*Repository`、`CsvUtils`、`FileCommitCoordinator`、`CsvFileTransaction`、`LibraryIntegrityValidator`、`ConfigLoader` | 往返与重启恢复、转义、损坏数据、配置加载、保存失败磁盘/内存回滚、临时文件清理 | 7.2–7.6、11.4 |
| 菜单操作或图形界面 | FR-15、FR-11、FR-12 | `ConsoleApp`、`AdminMenu`、`ReaderMenu`、`InputReader`、`ConsoleIO`/`StreamConsoleIO`、`ViewFormatter` | 非法输入不退出、空必填重试、确认分支、EOF 返回 0、端到端脚本流程、参数错误返回 2 | 8.1–8.5、10.4 |
| 程序编写风格（15 分） | NFR-04、NFR-08 | 分层包结构、`final` 类与私有字段、Javadoc、统一命名、原创纯 JDK 实现 | 代码审查；命名与注释检查；无调试代码/被注释旧代码/TODO | 3、4.2、4.6、9.9 |
| 设计方案（15 分） | NFR-03、NFR-04 | 领域封装、构造器注入与组合根、可注入 `Clock`、仓储与 `FileCommitCoordinator` 抽象、CSV 保存单元与回滚 | 设计文档与测试互相印证；`FileReplacer` 故障注入；`TestFixture.reload` | 4、5、7、9 |
| 程序稳定性（20 分） | NFR-01、NFR-02 | `LibraryException` 三层子类、`ValidationUtils`、服务前置校验、`LibraryIntegrityValidator`、`CsvFileTransaction` 回滚、`ViewFormatter.printError` | 异常输入、文件损坏、保存失败、删除限制、库存不足、重复归还等场景不崩溃且提示明确 | 6.6、7.4–7.6、8.4 |
| 编译和使用说明文档 | NFR-08 | `pom.xml`、`config/library.properties`、`README.md`、`docs/design.md`（本文件）、`docs/defense-guide.md`、`docs/demo-data/` | 按 README 在干净环境执行 `mvn clean package` 与 `java -jar`；用 `docs/demo-data/` 副本启动验证；核对配置默认值与退出码 | 11 |

### 12.3 术语表

| 中文 | English | 在本项目中的含义 |
|---|---|---|
| 图书 | Book | 按书目管理的馆藏记录，含总册数与可借册数 |
| 读者 | Reader | 借阅主体，含联系方式、状态与注册日期 |
| 借阅记录 | Borrow Record | 一次借出-归还生命周期记录，编号 `BR` 开头 |
| 可借册数 | Available Copies | `totalCopies - 该图书未归还记录数`（已删除图书置 0） |
| 逻辑删除 | Logical Delete | 状态置 `DELETED`，保留数据用于历史追溯，不再参与业务操作 |
| 在架 / 正常 | Active | 对象可查询、修改、借阅的状态 |
| 借阅中 | Borrowed | 未归还且当天不晚于应还日期 |
| 逾期未还 | Overdue | 未归还且当天晚于应还日期 |
| 已归还 | Returned | `returnedAt` 非空 |
| 应还日期 | Due Date | 借出日期 + `loan.period-days`，当天归还不算逾期 |
| 逾期天数 | Overdue Days | 归还时固化的 `max(0, DAYS.between(dueDate, returnDate))`；未归还时动态展示 |
| 罚款 | Fine | `fine.daily-rate × overdueDays`，保留 2 位小数，`HALF_UP`，仅归还时固化 |
| 业务规则 | Business Rules | `BusinessRules` 中的三项可配置规则 |
| 快照 / 恢复 | Snapshot / Restore | 仓储内存深拷贝，用于保存失败时回滚 |
| 保存单元 | Commit Unit / Transaction | 一次业务操作涉及的一组文件，全部成功或全部回滚 |
| 受控异常 | Controlled Exception | `LibraryException` 及其子类，中文消息面向用户 |
| 组合根 | Composition Root | `Main`，唯一创建并连接各层对象的位置 |
| 构造器注入 | Constructor Injection | 通过构造器参数传入依赖，不使用静态全局状态 |
| 派生状态 | Derived Status | 不持久化、由字段与当天日期实时计算的 `BorrowStatus` |
| 原子移动 | Atomic Move | `Files.move` 使用 `ATOMIC_MOVE` 替换目标文件，不支持时回退普通替换 |
| 数据目录 | Data Directory | 默认 `data/` 或 `--data-dir` 指定目录，存放三张 CSV |
