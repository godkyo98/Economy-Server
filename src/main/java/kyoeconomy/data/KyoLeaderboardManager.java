package kyoeconomy.data;

import kyoeconomy.lang.KyoLang;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.scores.PlayerTeam;
import net.minecraft.world.scores.Scoreboard;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

public class KyoLeaderboardManager {
  private static long lastUpdateTime = 0L;
  private static final long COOLDOWN_MS = 5 * 60 * 1000L; // 5 phút quét xếp hạng định kỳ

  private static volatile Map<UUID, Integer> cachedRanks = Map.of();
  private static volatile boolean initialized = false;

  private static final ChatFormatting[] RANK_COLORS = {
          ChatFormatting.GOLD,
          ChatFormatting.AQUA,
          ChatFormatting.LIGHT_PURPLE,
          ChatFormatting.GREEN,
          ChatFormatting.GRAY
  };

  public static void tick(MinecraftServer server) {
    long now = System.currentTimeMillis();
    if (!initialized || now - lastUpdateTime >= COOLDOWN_MS) {
      forceUpdate(server);
    }
  }

  public static void forceUpdate(MinecraftServer server) {
    if (server == null) return;
    updateLeaderboardTeams(server);
    lastUpdateTime = System.currentTimeMillis();
    initialized = true;
  }

  /**
   * Trả về thứ hạng (1-based) theo số dư hiện tại > 0 từ cache.
   * Trả về -1 nếu người chơi chưa có số dư dương.
   */
  public static int getPlayerRank(MinecraftServer server, UUID uuid) {
    if (uuid == null) return -1;
    if (!initialized && server != null) {
      forceUpdate(server);
    }
    return cachedRanks.getOrDefault(uuid, -1);
  }

  /**
   * Trả về Component danh hiệu Top 1..5 theo ngôn ngữ Client của người chơi,
   * hoặc Component.empty() nếu ngoài Top 5.
   */
  public static Component getFormattedTitle(MinecraftServer server, ServerPlayer player) {
    if (player == null) return Component.empty();
    int rank = getPlayerRank(server, player.getUUID());
    if (rank < 1 || rank > 5) return Component.empty();

    String prefix = KyoLang.tr(player, "leaderboard.rank." + rank);
    return Component.literal(prefix).withStyle(RANK_COLORS[rank - 1], ChatFormatting.BOLD);
  }

  private static void updateLeaderboardTeams(MinecraftServer server) {
    KyoEconomyState ecoState = KyoEconomyState.getServerState(server);
    var balances = ecoState.balances;
    Scoreboard scoreboard = server.getScoreboard();

    var sortedPositive = balances.entrySet().stream()
            .filter(entry -> entry.getKey() != null && entry.getValue() != null && entry.getValue() > 0L)
            .sorted((a, b) -> {
              int cmp = Long.compare(b.getValue(), a.getValue());
              return cmp != 0 ? cmp : a.getKey().compareTo(b.getKey());
            })
            .toList();

    Map<UUID, Integer> newRanks = new HashMap<>(sortedPositive.size());
    for (int i = 0; i < sortedPositive.size(); i++) {
      newRanks.put(sortedPositive.get(i).getKey(), i + 1);
    }
    cachedRanks = Map.copyOf(newRanks);

    for (int i = 0; i < 5; i++) {
      String teamName = "kyo_rank_" + (i + 1);
      PlayerTeam team = scoreboard.getPlayerTeam(teamName);
      if (team == null) {
        team = scoreboard.addPlayerTeam(teamName);
      }

      // Gỡ thành viên cũ khỏi hạng này
      Collection<String> oldMembers = new ArrayList<>(team.getPlayers());
      for (String member : oldMembers) {
        scoreboard.removePlayerFromTeam(member, team);
      }

      if (i < sortedPositive.size()) {
        UUID topUuid = sortedPositive.get(i).getKey();
        ServerPlayer p = server.getPlayerList().getPlayer(topUuid);

        // Lấy danh hiệu theo đúng ngôn ngữ Client của người giữ hạng (fallback en_us nếu offline)
        String prefix = KyoLang.tr(p, "leaderboard.rank." + (i + 1));
        team.setPlayerPrefix(Component.literal(prefix).withStyle(RANK_COLORS[i], ChatFormatting.BOLD));

        if (p != null) {
          scoreboard.addPlayerToTeam(p.getScoreboardName(), team);
        }
      } else {
        team.setPlayerPrefix(Component.empty());
      }
    }
  }
}