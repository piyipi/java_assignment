package com.library.config;

import com.library.exception.DataAccessException;
import com.library.exception.ValidationException;

import java.io.IOException;
import java.io.Reader;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Set;
import java.util.TreeSet;
import java.util.Properties;

/**
 * 业务规则配置加载器。
 *
 * <p>配置文件是可选的：文件不存在时使用 {@link BusinessRules#defaults()}；文件存在时逐项覆盖，
 * 未出现的键继续使用默认值。未知键、非数字或越界值都会导致启动失败，禁止静默忽略。</p>
 */
public final class ConfigLoader {

    /** 最大同时借阅数量配置键。 */
    public static final String KEY_MAX_ACTIVE = "borrow.max-active";

    /** 借阅期限配置键。 */
    public static final String KEY_LOAN_PERIOD = "loan.period-days";

    /** 每日罚款配置键。 */
    public static final String KEY_DAILY_FINE = "fine.daily-rate";

    private static final Set<String> ALLOWED_KEYS = Set.of(KEY_MAX_ACTIVE, KEY_LOAN_PERIOD, KEY_DAILY_FINE);

    /**
     * 从指定路径加载配置。
     *
     * @param configFile 配置文件路径；为 {@code null} 或文件不存在时使用默认值
     * @return 校验后的不可变业务规则
     * @throws DataAccessException 文件不可读、存在未知键或配置值非法时抛出
     */
    public BusinessRules load(Path configFile) {
        if (configFile == null || !Files.exists(configFile)) {
            return BusinessRules.defaults();
        }
        if (Files.isDirectory(configFile)) {
            throw new DataAccessException("配置文件路径是目录而不是文件：" + configFile);
        }

        Properties properties = new Properties();
        try (Reader reader = Files.newBufferedReader(configFile, StandardCharsets.UTF_8)) {
            properties.load(reader);
        } catch (IOException | IllegalArgumentException e) {
            throw new DataAccessException("读取配置文件失败：" + configFile + "（" + e.getMessage() + "）", e);
        }

        Set<String> unknownKeys = new TreeSet<>(properties.stringPropertyNames());
        unknownKeys.removeAll(ALLOWED_KEYS);
        if (!unknownKeys.isEmpty()) {
            throw new DataAccessException("配置文件 " + configFile + " 包含未知配置项：" + String.join(", ", unknownKeys));
        }

        BusinessRules defaults = BusinessRules.defaults();
        int maxActive = parseInteger(properties, configFile, KEY_MAX_ACTIVE, defaults.maxActiveLoans());
        int loanPeriod = parseInteger(properties, configFile, KEY_LOAN_PERIOD, defaults.loanPeriodDays());
        BigDecimal dailyFine = parseDecimal(properties, configFile, KEY_DAILY_FINE, defaults.dailyFineRate());

        try {
            return new BusinessRules(maxActive, loanPeriod, dailyFine);
        } catch (ValidationException e) {
            throw new DataAccessException("配置文件无效（" + configFile + "）：" + e.getMessage(), e);
        }
    }

    private int parseInteger(Properties properties, Path file, String key, int defaultValue) {
        if (!properties.containsKey(key)) {
            return defaultValue;
        }
        String raw = properties.getProperty(key, "").trim();
        try {
            return Integer.parseInt(raw);
        } catch (NumberFormatException e) {
            throw new DataAccessException("配置文件 " + file + " 中的 " + key + " 必须是整数，实际为：" + raw, e);
        }
    }

    private BigDecimal parseDecimal(Properties properties, Path file, String key, BigDecimal defaultValue) {
        if (!properties.containsKey(key)) {
            return defaultValue;
        }
        String raw = properties.getProperty(key, "").trim();
        if (raw.isEmpty()) {
            throw new DataAccessException("配置文件 " + file + " 中的 " + key + " 不能为空");
        }
        try {
            return new BigDecimal(raw);
        } catch (NumberFormatException e) {
            throw new DataAccessException("配置文件 " + file + " 中的 " + key + " 必须是数字，实际为：" + raw, e);
        }
    }
}
