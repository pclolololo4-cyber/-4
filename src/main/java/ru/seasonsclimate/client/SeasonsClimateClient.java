package ru.seasonsclimate.client;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.rendering.v1.HudRenderCallback;
import net.minecraft.class_1799;
import net.minecraft.class_1802;
import net.minecraft.class_1937;
import net.minecraft.class_2246;
import net.minecraft.class_2338;
import net.minecraft.class_2561;
import net.minecraft.class_2680;
import net.minecraft.class_310;
import java.util.List;
import java.util.Locale;

public final class SeasonsClimateClient implements ClientModInitializer {
    private static long lastHudUpdateMillis = 0L;
    private static String cachedSeason = "Зима";
    private static String cachedBodyText = "Тело: 36.6°C";
    private static String cachedAmbientText = "Вокруг: 18.0°C";
    private static String cachedCondition = "Комфортно";
    private static double cachedBodyTemperature = 36.6;
    private static int cachedTemperatureColor = 0xFF9FE0A0;
    private static final long TICKS_PER_DAY = 24_000L;
    private static final long TICKS_PER_SEASON = 8L * TICKS_PER_DAY;
    private static final String[] SEASONS = {"Зима", "Весна", "Лето", "Осень"};
    private static final double[] OFFSETS = {-13.0, 1.0, 14.0, 3.0};

    @Override
    public void onInitializeClient() {
        HudRenderCallback.EVENT.register((graphics, tickCounter) -> {
            class_310 minecraft = class_310.method_1551();
            if (minecraft.field_1724 == null || minecraft.field_1687 == null
                    || minecraft.field_1690.field_1842) {
                return;
            }

            // The expensive nearby-heat scan and all text formatting run once per second,
            // not every rendered frame. This removes hundreds of block lookups per frame.
            long now = System.currentTimeMillis();
            if (now - lastHudUpdateMillis >= 1000L) {
                var player = minecraft.field_1724;
                if (player.method_6032() <= 0.0F) {
                    cachedBodyTemperature = 36.6;
                }
                class_1937 level = player.method_37908();
                class_2338 pos = player.method_24515();
                long worldTime = Math.max(0L, level.method_8532());
                int seasonIndex = (int) ((worldTime / TICKS_PER_SEASON) % 4L);

                double ambient = calculateAmbient(level, pos, seasonIndex, worldTime);
                double effectiveAmbient = ambient + armorInsulation(player.method_31548().field_7548);
                effectiveAmbient += nearbyHeat(level, pos);

                if (effectiveAmbient < 18.0) {
                    cachedBodyTemperature -= Math.min(0.18, (18.0 - effectiveAmbient) * 0.006);
                } else if (effectiveAmbient > 28.0) {
                    cachedBodyTemperature += Math.min(0.14, (effectiveAmbient - 28.0) * 0.0045);
                } else if (cachedBodyTemperature < 36.6) {
                    cachedBodyTemperature = Math.min(36.6, cachedBodyTemperature + 0.025);
                } else if (cachedBodyTemperature > 36.6) {
                    cachedBodyTemperature = Math.max(36.6, cachedBodyTemperature - 0.025);
                }
                cachedBodyTemperature = Math.max(24.0, Math.min(43.0, cachedBodyTemperature));

                cachedSeason = SEASONS[seasonIndex];
                cachedAmbientText = String.format(Locale.ROOT, "Вокруг: %.1f°C", ambient);
                cachedBodyText = String.format(Locale.ROOT, "Тело: %.1f°C", cachedBodyTemperature);
                cachedCondition = cachedBodyTemperature <= 35.0 ? "Переохлаждение"
                        : cachedBodyTemperature < 36.0 ? "Холодно"
                        : cachedBodyTemperature >= 38.0 ? "Перегрев"
                        : cachedBodyTemperature > 37.2 ? "Жарко" : "Комфортно";
                cachedTemperatureColor = temperatureColor(cachedBodyTemperature);
                lastHudUpdateMillis = now;
            }

            int x = 8;
            int y = 8;
            int width = Math.max(
                    minecraft.field_1772.method_1727(cachedBodyText),
                    Math.max(minecraft.field_1772.method_1727(cachedAmbientText),
                            Math.max(minecraft.field_1772.method_1727(cachedSeason),
                                    minecraft.field_1772.method_1727(cachedCondition)))
            ) + 16;
            int height = 52;
            graphics.method_25294(x, y, x + width, y + height, 0x990B1118);
            graphics.method_25294(x, y, x + 3, y + height, 0xFF79BFFF);
            graphics.method_51439(minecraft.field_1772, class_2561.method_43470(cachedSeason), x + 9, y + 6, 0xFFFFD56A, false);
            graphics.method_51439(minecraft.field_1772, class_2561.method_43470(cachedBodyText), x + 9, y + 18, 0xFFFFFFFF, false);
            graphics.method_51439(minecraft.field_1772, class_2561.method_43470(cachedAmbientText), x + 9, y + 30, 0xFFB8D7E8, false);
            graphics.method_51439(minecraft.field_1772, class_2561.method_43470(cachedCondition), x + 9, y + 41, cachedTemperatureColor, false);
        });
    }

    private static double calculateAmbient(class_1937 level, class_2338 pos, int seasonIndex, long worldTime) {
        double biome = level.method_23753(pos).comp_349().method_8712();
        double temperature = 18.0 + (biome - 0.8) * 18.0 + OFFSETS[seasonIndex];

        long timeOfDay = Math.floorMod(worldTime, TICKS_PER_DAY);
        if (timeOfDay >= 13_000L && timeOfDay <= 23_000L) temperature -= 5.0;
        temperature -= Math.max(0, pos.method_10264() - 64) * 0.035;
        if (level.method_8419()) temperature -= 3.0;
        if (level.method_8546()) temperature -= 2.0;

        if (seasonIndex == 0 && level.method_8419() && level.method_8311(pos)) {
            temperature -= level.method_8546() ? 7.0 : 4.0;
        } else if (!level.method_8311(pos)) {
            temperature += 2.0;
        }
        return temperature;
    }

    private static double armorInsulation(List<class_1799> armor) {
        double value = 0.0;
        for (class_1799 stack : armor) {
            if (stack.method_7960()) continue;
            if (stack.method_31574(class_1802.field_8267) || stack.method_31574(class_1802.field_8577)
                    || stack.method_31574(class_1802.field_8570) || stack.method_31574(class_1802.field_8370)) value += 5.0;
            else if (stack.method_31574(class_1802.field_8862) || stack.method_31574(class_1802.field_8678)
                    || stack.method_31574(class_1802.field_8416) || stack.method_31574(class_1802.field_8753)) value += 1.0;
            else if (stack.method_31574(class_1802.field_8743) || stack.method_31574(class_1802.field_8523)
                    || stack.method_31574(class_1802.field_8396) || stack.method_31574(class_1802.field_8660)) value -= 2.0;
            else if (stack.method_31574(class_1802.field_8805) || stack.method_31574(class_1802.field_8058)
                    || stack.method_31574(class_1802.field_8348) || stack.method_31574(class_1802.field_8285)) value -= 3.0;
            else if (stack.method_31574(class_1802.field_22027) || stack.method_31574(class_1802.field_22028)
                    || stack.method_31574(class_1802.field_22029) || stack.method_31574(class_1802.field_22030)) value -= 2.0;
        }
        return value;
    }

    private static double nearbyHeat(class_1937 level, class_2338 center) {
        class_2338 min = center.method_10069(-6, -3, -6);
        class_2338 max = center.method_10069(6, 3, 6);
        double best = 0.0;
        java.util.Iterator<class_2338> positions = class_2338.method_20437(min, max).iterator();
        while (positions.hasNext()) {
            class_2338 pos = positions.next();
            class_2680 state = level.method_8320(pos);
            boolean heatSource = state.method_27852(class_2246.field_17350) || state.method_27852(class_2246.field_23860)
                    || state.method_27852(class_2246.field_10036) || state.method_27852(class_2246.field_22089)
                    || state.method_27852(class_2246.field_10181) || state.method_27852(class_2246.field_16333)
                    || state.method_27852(class_2246.field_16334) || state.method_27852(class_2246.field_10164);
            if (!heatSource) continue;
            double dx = pos.method_10263() - center.method_10263();
            double dy = pos.method_10264() - center.method_10264();
            double dz = pos.method_10260() - center.method_10260();
            double distance = Math.sqrt(dx * dx + dy * dy + dz * dz);
            best = Math.max(best, Math.max(0.0, 18.0 - distance * 3.0));
        }
        return best;
    }

    private static int temperatureColor(double bodyTemperature) {
        if (bodyTemperature <= 33.0) return 0xFF79BFFF;
        if (bodyTemperature < 35.5) return 0xFF9BD8F5;
        if (bodyTemperature >= 39.0) return 0xFFFF765F;
        if (bodyTemperature >= 37.8) return 0xFFFFB05C;
        return 0xFF9FE0A0;
    }
}
