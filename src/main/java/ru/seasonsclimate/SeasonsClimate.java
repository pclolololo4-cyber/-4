package ru.seasonsclimate;

import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.DoubleArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;

import net.minecraft.class_1293;
import net.minecraft.class_1294;
import net.minecraft.class_1799;
import net.minecraft.class_1802;
import net.minecraft.class_1937;
import net.minecraft.class_2246;
import net.minecraft.class_2338;
import net.minecraft.class_2398;
import net.minecraft.class_2680;
import net.minecraft.class_2741;
import net.minecraft.class_3218;
import net.minecraft.class_3222;
import net.minecraft.server.MinecraftServer;
import java.util.List;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

public final class SeasonsClimate implements ModInitializer {
    public static final String MOD_ID = "seasons_climate";

    // Eight Minecraft days per season; one full year is 32 Minecraft days.
    private static final long DAYS_PER_SEASON = 8L;
    private static final long TICKS_PER_DAY = 24_000L;
    private static final long TICKS_PER_SEASON = DAYS_PER_SEASON * TICKS_PER_DAY;
    private static int tickCounter = 0;
    private static int climateCounter = 0;
    private static Season forcedSeason = null;
    private static int precipitationIntensity = 100;
    private static Double forcedAmbientTemperature = null;

    private static final Map<UUID, Double> BODY_TEMPERATURES = new HashMap<>();

    private enum Season {
        WINTER("Зима", -13.0),
        SPRING("Весна", 1.0),
        SUMMER("Лето", 14.0),
        AUTUMN("Осень", 3.0);

        final String displayName;
        final double offset;

        Season(String displayName, double offset) {
            this.displayName = displayName;
            this.offset = offset;
        }
    }

    @Override
    public void onInitialize() {
        ServerTickEvents.END_SERVER_TICK.register(SeasonsClimate::onServerTick);
        CommandRegistrationCallback.EVENT.register((dispatcher, registryAccess, environment) -> {
            registerClimateCommands(dispatcher);
        });
    }

    @SuppressWarnings({"rawtypes", "unchecked"})
    private static void registerClimateCommands(CommandDispatcher dispatcher) {
        // Brigadier command tree. Admin-only to avoid accidental changes on shared servers.
        LiteralArgumentBuilder root = LiteralArgumentBuilder.literal("climate")
                .executes(context -> 1);

        LiteralArgumentBuilder season = LiteralArgumentBuilder.literal("season");
        season.then(LiteralArgumentBuilder.literal("winter").executes(ctx -> { forcedSeason = Season.WINTER; return 1; }));
        season.then(LiteralArgumentBuilder.literal("spring").executes(ctx -> { forcedSeason = Season.SPRING; return 1; }));
        season.then(LiteralArgumentBuilder.literal("summer").executes(ctx -> { forcedSeason = Season.SUMMER; return 1; }));
        season.then(LiteralArgumentBuilder.literal("autumn").executes(ctx -> { forcedSeason = Season.AUTUMN; return 1; }));
        season.then(LiteralArgumentBuilder.literal("auto").executes(ctx -> { forcedSeason = null; return 1; }));
        root.then(season);

        root.then(LiteralArgumentBuilder.literal("rain")
                .then(com.mojang.brigadier.builder.RequiredArgumentBuilder
                        .<Object, Integer>argument("level", IntegerArgumentType.integer(0, 100))
                        .executes(ctx -> {
                            precipitationIntensity = IntegerArgumentType.getInteger(ctx, "level");
                            return 1;
                        })));

        root.then(LiteralArgumentBuilder.literal("temperature")
                .then(com.mojang.brigadier.builder.RequiredArgumentBuilder
                        .<Object, Double>argument("celsius", DoubleArgumentType.doubleArg(-50.0, 60.0))
                        .executes(ctx -> {
                            forcedAmbientTemperature = DoubleArgumentType.getDouble(ctx, "celsius");
                            return 1;
                        }))
                .then(LiteralArgumentBuilder.literal("auto").executes(ctx -> {
                    forcedAmbientTemperature = null;
                    return 1;
                })));

        root.then(LiteralArgumentBuilder.literal("reset").executes(ctx -> {
            forcedSeason = null;
            precipitationIntensity = 100;
            forcedAmbientTemperature = null;
            return 1;
        }));

        dispatcher.register(root);
    }

    private static void onServerTick(MinecraftServer server) {
        if (++tickCounter < 20) return;
        tickCounter = 0;

        long worldTime = Math.max(0L, server.method_30002().method_8532());
        Season season = forcedSeason != null ? forcedSeason : seasonAt(worldTime);
        // Seasonal weather is controlled by the mod in the Overworld.
        class_3218 overworld = server.method_30002();
        if (season == Season.WINTER) {
            // Keep vanilla rain rendering off in winter. Snow is rendered by the
            // dedicated blizzard particles and accumulated as snow layers below.
            if (overworld.method_8419() || overworld.method_8546()) {
                overworld.method_27910(1_000_000, 0, false, false);
            }
        } else if (season == Season.AUTUMN && precipitationIntensity > 0) {
            boolean storm = precipitationIntensity >= 80;
            if (!overworld.method_8419() || overworld.method_8546() != storm) {
                overworld.method_27910(0, 1_000_000, true, storm);
            }
        } else if (overworld.method_8419() || overworld.method_8546()) {
            overworld.method_27910(1_000_000, 0, false, false);
        }

        java.util.Set<UUID> onlineIds = new java.util.HashSet<>();
        for (class_3222 player : server.method_3760().method_14571()) {
            UUID playerId = player.method_5667();
            onlineIds.add(playerId);
            if (player.method_6032() <= 0.0F) {
                BODY_TEMPERATURES.remove(playerId);
                continue;
            }
            double ambientTemperature = calculateTemperature(player, season, worldTime);
            double bodyTemperature = updateBodyTemperature(player, ambientTemperature);
            applyTemperatureEffects(player, bodyTemperature);
            if (season == Season.WINTER) {
                emitBlizzardParticles(player);
            }
        }

        BODY_TEMPERATURES.keySet().retainAll(onlineIds);

        // Run block climate updates less often to limit server cost.
        if (++climateCounter >= 10) {
            climateCounter = 0;
            for (class_3222 player : server.method_3760().method_14571()) {
                updateSeasonalBlocks(player, season, worldTime);
            }
        }
    }

    private static void emitBlizzardParticles(class_3222 player) {
        class_1937 level = player.method_37908();
        if (!(level instanceof class_3218 serverLevel)
                || !level.method_8311(player.method_24515())) {
            return;
        }

        // Decorative snowflake particles are emitted around each affected player.
        class_2338 pos = player.method_24515();
        serverLevel.method_14199(
                class_2398.field_28013,
                pos.method_10263() + 0.5,
                pos.method_10264() + 1.2,
                pos.method_10260() + 0.5,
                Math.max(0, (int) (precipitationIntensity * 2.2)),
                5.5,
                3.0,
                5.5,
                0.12
        );
    }


    private static double updateBodyTemperature(class_3222 player, double ambientTemperature) {
        UUID id = player.method_5667();
        double body = BODY_TEMPERATURES.getOrDefault(id, 36.6);

        // A stronger thermal response makes severe exposure noticeable within
        // a reasonable gameplay period. Clothing and nearby heat affect ambientTemperature.
        double delta = 36.6 - body;
        if (ambientTemperature < 18.0) {
            double cooling = Math.min(0.18, (18.0 - ambientTemperature) * 0.006);
            body -= cooling;
        } else if (ambientTemperature > 28.0) {
            double warming = Math.min(0.14, (ambientTemperature - 28.0) * 0.0045);
            body += warming;
        } else if (body < 36.6) {
            body = Math.min(36.6, body + 0.025);
        } else if (body > 36.6) {
            body = Math.max(36.6, body - 0.025);
        }

        // Do not clamp at 30C: severe hypothermia must continue into critical stages.
        body = Math.max(24.0, Math.min(43.0, body));
        BODY_TEMPERATURES.put(id, body);
        return body;
    }

    private static void applyTemperatureEffects(class_3222 player, double bodyTemperature) {
        if (bodyTemperature <= 33.0) {
            player.method_32317(Math.min(140, player.method_32312() + 30));
        } else {
            player.method_32317(Math.max(0, player.method_32312() - 30));
        }

        if (bodyTemperature <= 30.0) {
            player.method_6092(new class_1293(class_1294.field_5909, 80, 2, false, false, true));
            player.method_6092(new class_1293(class_1294.field_5911, 80, 1, false, false, true));
            player.method_6092(new class_1293(class_1294.field_5903, 80, 1, false, false, true));
        } else if (bodyTemperature <= 32.0) {
            player.method_6092(new class_1293(class_1294.field_5909, 80, 1, false, false, true));
            player.method_6092(new class_1293(class_1294.field_5911, 80, 0, false, false, true));
        } else if (bodyTemperature <= 34.0) {
            player.method_6092(new class_1293(class_1294.field_5909, 80, 0, false, false, true));
        } else if (bodyTemperature >= 40.0) {
            player.method_6092(new class_1293(class_1294.field_5909, 80, 1, false, false, true));
            player.method_6092(new class_1293(class_1294.field_5903, 80, 1, false, false, true));
        } else if (bodyTemperature >= 38.5) {
            player.method_6092(new class_1293(class_1294.field_5903, 80, 0, false, false, true));
        }
    }

    private static void updateSeasonalBlocks(class_3222 player, Season season, long worldTime) {
        class_1937 level = player.method_37908();
        class_2338 center = player.method_24515();
        if (level.method_27983() == class_1937.field_25180 || level.method_27983() == class_1937.field_25181) return;

        double localTemp = calculateTemperature(player, season, worldTime);
        boolean freezing = season == Season.WINTER && localTemp <= 0.0;
        boolean melting = (season == Season.SPRING || season == Season.SUMMER) && localTemp >= 2.0;
        if (!freezing && !melting) return;

        // Small player-centred scan keeps updates limited to loaded, active areas.
        class_2338.method_20437(
                center.method_10069(-7, -2, -7),
                center.method_10069(7, 2, 7)
        ).forEach(pos -> {
            if (!level.method_22340(pos) || !level.method_8311(pos.method_10084())) return;

            class_2680 state = level.method_8320(pos);
            if (freezing) {
                if (state.method_27852(class_2246.field_10382) && level.method_8316(pos).method_15771()) {
                    if (level.field_9229.method_43048(5) == 0) {
                        level.method_8501(pos, class_2246.field_10295.method_9564());
                    }
                    return;
                }

                class_2338 above = pos.method_10084();
                if (state.method_51367() && level.method_8320(above).method_26215()
                        && level.method_23753(pos).comp_349().method_33599(pos)
                        && level.field_9229.method_43048(5) == 0) {
                    level.method_8501(
                            above,
                            class_2246.field_10477.method_9564().method_11657(class_2741.field_12536, 1)
                    );
                } else if (state.method_27852(class_2246.field_10477)
                        && state.method_11654(class_2741.field_12536) < 8
                        && level.field_9229.method_43048(12) == 0) {
                    level.method_8501(
                            pos,
                            state.method_11657(
                                    class_2741.field_12536,
                                    state.method_11654(class_2741.field_12536) + 1
                            )
                    );
                }
            } else if (melting && level.field_9229.method_43048(30) == 0) {
                if (state.method_27852(class_2246.field_10295)) {
                    level.method_8501(pos, class_2246.field_10382.method_9564());
                } else if (state.method_27852(class_2246.field_10477)) {
                    int layers = state.method_11654(class_2741.field_12536);
                    if (layers <= 1) {
                        level.method_8650(pos, false);
                    } else {
                        level.method_8501(
                                pos,
                                state.method_11657(class_2741.field_12536, layers - 1)
                        );
                    }
                } else if (state.method_27852(class_2246.field_10491)) {
                    level.method_8501(pos, class_2246.field_10382.method_9564());
                }
            }
        });
    }

    private static Season seasonAt(long worldTime) {
        long seasonIndex = (worldTime / TICKS_PER_SEASON) % 4L;
        return Season.values()[(int) seasonIndex];
    }

    private static double calculateTemperature(class_3222 player, Season season, long worldTime) {
        class_1937 level = player.method_37908();
        class_2338 pos = player.method_24515();

        // Biome temperature is the climate baseline. Season, altitude, night and weather
        // are layered on top so the result changes naturally across the world.
        double biome = level.method_23753(pos).comp_349().method_8712();
        double temperature = 18.0 + (biome - 0.8) * 18.0 + season.offset;

        long timeOfDay = Math.floorMod(worldTime, TICKS_PER_DAY);
        boolean night = timeOfDay >= 13_000L && timeOfDay <= 23_000L;
        if (night) temperature -= 5.0;

        temperature -= Math.max(0, pos.method_10264() - 64) * 0.035;

        if (level.method_8419()) temperature -= 3.0;
        if (level.method_8546()) temperature -= 2.0;

        // Wind chill is stronger in winter storms, but shelter blocks most of it.
        if (season == Season.WINTER && level.method_8419() && level.method_8311(pos)) {
            temperature -= level.method_8546() ? 7.0 : 4.0;
        } else if (!level.method_8311(pos)) {
            temperature += 2.0;
        }

        if (forcedAmbientTemperature != null) {
            temperature = forcedAmbientTemperature;
        }
        temperature += armorInsulation(player);
        temperature += nearbyHeat(level, pos);

        return temperature;
    }

    private static double armorInsulation(class_3222 player) {
        double insulation = 0.0;
        List<class_1799> armor = player.method_31548().field_7548;

        for (class_1799 stack : armor) {
            if (stack.method_7960()) continue;

            if (isLeatherArmor(stack)) insulation += 5.0;
            else if (isGoldArmor(stack)) insulation += 1.0;
            else if (isIronArmor(stack)) insulation -= 2.0;
            else if (isDiamondArmor(stack)) insulation -= 3.0;
            else if (isNetheriteArmor(stack)) insulation -= 2.0;
        }
        return insulation;
    }

    private static boolean isLeatherArmor(class_1799 s) {
        return s.method_31574(class_1802.field_8267) || s.method_31574(class_1802.field_8577)
                || s.method_31574(class_1802.field_8570) || s.method_31574(class_1802.field_8370);
    }

    private static boolean isGoldArmor(class_1799 s) {
        return s.method_31574(class_1802.field_8862) || s.method_31574(class_1802.field_8678)
                || s.method_31574(class_1802.field_8416) || s.method_31574(class_1802.field_8753);
    }

    private static boolean isIronArmor(class_1799 s) {
        return s.method_31574(class_1802.field_8743) || s.method_31574(class_1802.field_8523)
                || s.method_31574(class_1802.field_8396) || s.method_31574(class_1802.field_8660);
    }

    private static boolean isDiamondArmor(class_1799 s) {
        return s.method_31574(class_1802.field_8805) || s.method_31574(class_1802.field_8058)
                || s.method_31574(class_1802.field_8348) || s.method_31574(class_1802.field_8285);
    }

    private static boolean isNetheriteArmor(class_1799 s) {
        return s.method_31574(class_1802.field_22027) || s.method_31574(class_1802.field_22028)
                || s.method_31574(class_1802.field_22029) || s.method_31574(class_1802.field_22030);
    }

    private static double nearbyHeat(class_1937 level, class_2338 center) {
        class_2338 min = center.method_10069(-6, -3, -6);
        class_2338 max = center.method_10069(6, 3, 6);
        double best = 0.0;

        java.util.Iterator<class_2338> positions = class_2338.method_20437(min, max).iterator();
        while (positions.hasNext()) {
            class_2338 pos = positions.next();
            class_2680 state = level.method_8320(pos);
            boolean heatSource = state.method_27852(class_2246.field_17350)
                    || state.method_27852(class_2246.field_23860)
                    || state.method_27852(class_2246.field_10036)
                    || state.method_27852(class_2246.field_22089)
                    || state.method_27852(class_2246.field_10181)
                    || state.method_27852(class_2246.field_16333)
                    || state.method_27852(class_2246.field_16334)
                    || state.method_27852(class_2246.field_10164);
            if (!heatSource) continue;

            double dx = pos.method_10263() - center.method_10263();
            double dy = pos.method_10264() - center.method_10264();
            double dz = pos.method_10260() - center.method_10260();
            double distance = Math.sqrt(dx * dx + dy * dy + dz * dz);
            double contribution = Math.max(0.0, 18.0 - distance * 3.0);
            best = Math.max(best, contribution);
        }
        return best;
    }

}
