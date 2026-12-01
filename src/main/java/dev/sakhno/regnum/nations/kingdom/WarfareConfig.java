package dev.sakhno.regnum.nations.kingdom;

import dev.sakhno.regnum.nations.RegnumNations;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.*;
import java.util.Properties;
import net.fabricmc.loader.api.FabricLoader;

/** Schedules use UTC and freeze both timestamps at declaration. */
final class WarfareConfig {
    static int captureSeconds=480, defenseSeconds=60, cooldownSeconds=172800, truceSeconds=172800;
    static final int CAPTURE_RADIUS=8, AREA_RADIUS=24, MAX_ACTIVE=64;
    static final Schedule DEFAULT=new Schedule(LocalTime.of(17,0),6*3600,12*3600,2700);
    static Schedule schedule=DEFAULT;

    record Schedule(LocalTime start,int windowSeconds,int noticeSeconds,int durationSeconds) {
        Schedule {
            if (durationSeconds>windowSeconds) throw new IllegalArgumentException("Siege duration exceeds the daily window");
        }
        long nextStart(long now) {
            Instant eligible=Instant.ofEpochMilli(now).plusSeconds(noticeSeconds);
            LocalDate day=eligible.atOffset(ZoneOffset.UTC).toLocalDate().minusDays(1);
            for (int i=0;i<3;i++,day=day.plusDays(1)) {
                Instant opens=day.atTime(start).toInstant(ZoneOffset.UTC);
                Instant begins=eligible.isAfter(opens)?eligible:opens;
                if (!begins.plusSeconds(durationSeconds).isAfter(opens.plusSeconds(windowSeconds))) return begins.toEpochMilli();
            }
            throw new IllegalStateException("No eligible daily siege window");
        }
    }

    static void load() {
        schedule=DEFAULT; captureSeconds=480; defenseSeconds=60; cooldownSeconds=172800; truceSeconds=172800;
        Path path=FabricLoader.getInstance().getConfigDir().resolve("regnum-nations-warfare.properties");
        try {
            Properties p=new Properties();
            if (Files.exists(path)) { try (var in=Files.newInputStream(path)) { p.load(in); } }
            else Files.writeString(path,"""
                    # UTC every day. Existing siege deadlines and goals are retained.
                    windowStartUtc=17:00
                    windowSeconds=21600
                    minimumNoticeSeconds=43200
                    preparationSeconds=43200
                    siegeDurationSeconds=2700
                    captureSeconds=480
                    defenseHoldSeconds=60
                    repeatCooldownSeconds=172800
                    truceSeconds=172800
                    """);
            int notice=Math.max(read(p,"preparationSeconds",43200,0,604800),read(p,"minimumNoticeSeconds",43200,0,604800));
            int duration=read(p,"siegeDurationSeconds",2700,30,86400);
            int capture=read(p,"captureSeconds",480,1,duration-1);
            int defense=read(p,"defenseHoldSeconds",60,1,duration-1);
            int cooldown=read(p,"repeatCooldownSeconds",172800,0,2592000);
            int truce=read(p,"truceSeconds",172800,0,2592000);
            schedule=new Schedule(LocalTime.parse(p.getProperty("windowStartUtc","17:00")),read(p,"windowSeconds",21600,30,86400),notice,duration);
            captureSeconds=capture; defenseSeconds=defense; cooldownSeconds=cooldown; truceSeconds=truce;
        } catch (Exception failure) { RegnumNations.LOGGER.warn("Cannot read warfare configuration; using defaults",failure); }
    }

    private static int read(Properties p,String key,int fallback,int min,int max) {
        return Math.clamp(Integer.parseInt(p.getProperty(key,Integer.toString(fallback))),min,max);
    }
}
