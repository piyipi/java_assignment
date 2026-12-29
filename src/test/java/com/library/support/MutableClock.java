package com.library.support;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;

/**
 * 测试用可推进时钟：使用 UTC 固定时区，按 ISO 本地日期时间设置瞬时时刻。
 */
public final class MutableClock extends Clock {

    private Instant instant;
    private final ZoneId zone;

    public MutableClock(String localDateTime) {
        this(localDateTime, ZoneOffset.UTC);
    }

    private MutableClock(String localDateTime, ZoneId zone) {
        this.instant = LocalDateTime.parse(localDateTime).atZone(zone).toInstant();
        this.zone = zone;
    }

    public void set(String localDateTime) {
        this.instant = LocalDateTime.parse(localDateTime).atZone(zone).toInstant();
    }

    public void plusDays(long days) {
        this.instant = instant.plusSeconds(days * 86_400L);
    }

    public void plusHours(long hours) {
        this.instant = instant.plusSeconds(hours * 3_600L);
    }

    @Override
    public ZoneId getZone() {
        return zone;
    }

    @Override
    public Clock withZone(ZoneId newZone) {
        return new FixedView(instant, newZone);
    }

    @Override
    public Instant instant() {
        return instant;
    }

    private static final class FixedView extends Clock {
        private final Instant instant;
        private final ZoneId zone;

        private FixedView(Instant instant, ZoneId zone) {
            this.instant = instant;
            this.zone = zone;
        }

        @Override
        public ZoneId getZone() {
            return zone;
        }

        @Override
        public Clock withZone(ZoneId newZone) {
            return new FixedView(instant, newZone);
        }

        @Override
        public Instant instant() {
            return instant;
        }
    }
}
