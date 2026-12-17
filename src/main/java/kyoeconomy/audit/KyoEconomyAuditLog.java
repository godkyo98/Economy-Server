package kyoeconomy.audit;

import kyoeconomy.KyoEconomy;
import net.fabricmc.loader.api.FabricLoader;

import java.io.BufferedWriter;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Locale;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;

/**
 * Nhật ký kiểm toán (Audit Log) bất đồng bộ theo ngày, lưu UTF-8 tại config/kyoeconomy/logs/.
 * An toàn với TPS server nhờ đẩy toàn bộ I/O sang một daemon thread duy nhất.
 */
public final class KyoEconomyAuditLog {
  private static final Path LOG_DIR = FabricLoader.getInstance().getConfigDir().resolve("kyoeconomy/logs");
  private static final DateTimeFormatter TIME_FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");
  private static final DateTimeFormatter FILE_DATE_FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd");
  private static final long RETENTION_DAYS = 30L;

  private static final ExecutorService EXECUTOR = Executors.newSingleThreadExecutor(runnable -> {
    Thread thread = new Thread(runnable, "KyoEconomy-AuditLog");
    thread.setDaemon(true);
    return thread;
  });

  private static LocalDate lastCleanupDate = null;

  private KyoEconomyAuditLog() {
  }

  public static void logMoney(String action, UUID uuid, String name, long deltaHao, long beforeHao, long afterHao, String note) {
    StringBuilder sb = new StringBuilder();
    sb.append(sanitize(action))
            .append(" | uuid=").append(uuid != null ? uuid : "-")
            .append(" | name=").append(sanitize(name))
            .append(" | deltaHao=").append(deltaHao)
            .append(" | beforeHao=").append(beforeHao)
            .append(" | afterHao=").append(afterHao);
    if (note != null && !note.isBlank()) {
      sb.append(" | note=").append(sanitize(note));
    }
    submit(sb.toString());
  }

  public static void logTransfer(String action,
                                 UUID fromUuid, String fromName, long fromBefore, long fromAfter,
                                 UUID toUuid, String toName, long toBefore, long toAfter,
                                 long amountHao) {
    String line = sanitize(action)
            + " | amountHao=" + amountHao
            + " | from=" + (fromUuid != null ? fromUuid : "-") + "(" + sanitize(fromName) + ") " + fromBefore + "->" + fromAfter
            + " | to=" + (toUuid != null ? toUuid : "-") + "(" + sanitize(toName) + ") " + toBefore + "->" + toAfter;
    submit(line);
  }

  public static void logRejected(String action, UUID uuid, String detail) {
    String line = "REJECTED:" + sanitize(action)
            + " | uuid=" + (uuid != null ? uuid : "-")
            + " | detail=" + sanitize(detail);
    submit(line);
  }

  public static void logMarket(String action, String detail) {
    String line = sanitize(action) + " | " + sanitize(detail);
    submit(line);
  }

  /**
   * Đợi ghi nốt toàn bộ dòng log đang chờ trong hàng đợi mà không tắt executor
   * (an toàn khi dừng/mở lại thế giới singleplayer trong cùng JVM).
   */
  public static void flush() {
    try {
      EXECUTOR.submit(() -> {
      }).get(3L, TimeUnit.SECONDS);
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
    } catch (Exception e) {
      KyoEconomy.LOGGER.warn("[KyoEconomy] Không thể flush Audit Log kịp trong 3 giây: {}", e.getMessage());
    }
  }

  private static void submit(String payload) {
    LocalDateTime now = LocalDateTime.now(ZoneId.systemDefault());
    final LocalDate date = now.toLocalDate();
    final String formattedLine = "[" + now.format(TIME_FMT) + "] " + payload;
    try {
      EXECUTOR.execute(() -> writeLine(date, formattedLine));
    } catch (Exception e) {
      KyoEconomy.LOGGER.warn("[KyoEconomy] Không thể xếp hàng Audit Log: {}", e.getMessage());
    }
  }

  private static synchronized void writeLine(LocalDate date, String formattedLine) {
    try {
      Files.createDirectories(LOG_DIR);
      if (!date.equals(lastCleanupDate)) {
        lastCleanupDate = date;
        cleanupOldLogs(date);
      }
      Path logFile = LOG_DIR.resolve("audit-" + date.format(FILE_DATE_FMT) + ".log");
      try (BufferedWriter writer = Files.newBufferedWriter(
              logFile,
              StandardCharsets.UTF_8,
              StandardOpenOption.CREATE,
              StandardOpenOption.APPEND
      )) {
        writer.write(formattedLine);
        writer.newLine();
      }
    } catch (IOException e) {
      KyoEconomy.LOGGER.error("[KyoEconomy] Lỗi khi ghi Audit Log!", e);
    }
  }

  private static void cleanupOldLogs(LocalDate today) {
    final LocalDate cutoff = today.minusDays(RETENTION_DAYS);
    try (Stream<Path> files = Files.list(LOG_DIR)) {
      files.filter(path -> Files.isRegularFile(path)).forEach(path -> {
        String fileName = path.getFileName().toString().toLowerCase(Locale.ROOT);
        if (!fileName.startsWith("audit-") || !fileName.endsWith(".log")) return;
        String datePart = fileName.substring(6, fileName.length() - 4);
        try {
          LocalDate fileDate = LocalDate.parse(datePart, FILE_DATE_FMT);
          if (fileDate.isBefore(cutoff)) {
            Files.deleteIfExists(path);
          }
        } catch (Exception ignored) {
        }
      });
    } catch (IOException ignored) {
    }
  }

  private static String sanitize(String input) {
    if (input == null || input.isEmpty()) return "-";
    return input.replace('\r', ' ').replace('\n', ' ').replace('\t', ' ').trim();
  }
}