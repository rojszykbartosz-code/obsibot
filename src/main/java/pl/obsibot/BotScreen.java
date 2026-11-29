package pl.obsibot;

import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.tooltip.Tooltip;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.client.gui.widget.SliderWidget;
import net.minecraft.client.gui.widget.TextFieldWidget;
import net.minecraft.text.Text;

import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.IntConsumer;
import java.util.function.IntSupplier;

public class BotScreen extends Screen {
    private static final int PW = 330, PH = 238, COL = 150, STEP = 24;
    private int left, top;

    public BotScreen() { super(Text.literal("Obsidian Bot")); }

    // ---------- widgety ----------
    private static class IntSlider extends SliderWidget {
        final String label, unit; final int min, max; final IntConsumer set;
        IntSlider(int x, int y, int w, String label, String unit, int min, int max, IntSupplier get, IntConsumer set) {
            super(x, y, w, 20, Text.empty(), (get.getAsInt() - min) / (double) (max - min));
            this.label = label; this.unit = unit; this.min = min; this.max = max; this.set = set;
            updateMessage();
        }
        int val() { return min + (int) Math.round(value * (max - min)); }
        @Override protected void updateMessage() { setMessage(Text.literal(label + ": §e" + val() + unit)); }
        @Override protected void applyValue() { set.accept(val()); }
    }

    private ButtonWidget toggle(int x, int y, String label, String tip, BooleanSupplier get, Consumer<Boolean> set) {
        ButtonWidget b = ButtonWidget.builder(toggleText(label, get.getAsBoolean()), btn -> {
            set.accept(!get.getAsBoolean());
            btn.setMessage(toggleText(label, get.getAsBoolean()));
        }).dimensions(x, y, COL, 20).tooltip(Tooltip.of(Text.literal(tip))).build();
        return b;
    }

    private static Text toggleText(String label, boolean on) {
        return Text.literal(label + ": " + (on ? "§aON" : "§cOFF"));
    }

    private Text startText() {
        return Text.literal(ObsidianBotClient.enabled ? "§c§l■ ZATRZYMAJ BOTA" : "§a§l▶ START");
    }

    // ---------- layout ----------
    @Override
    protected void init() {
        ObsiConfig cfg = ObsiConfig.I;
        left = (width - PW) / 2;
        top = (height - PH) / 2;
        int lx = left + 10, rx = left + PW - 10 - COL, y = top + 34;

        // lewa kolumna
        addDrawableChild(new IntSlider(lx, y, COL, "Zasięg", " bl.", 1, 10, () -> cfg.range, v -> cfg.range = v));
        addDrawableChild(new IntSlider(lx, y + STEP, COL, "Czekaj przed /home", " s", 1, 10, () -> cfg.idleSeconds, v -> cfg.idleSeconds = v));
        addDrawableChild(new IntSlider(lx, y + STEP * 2, COL, "Czas w portalu", " s", 5, 30, () -> cfg.portalSeconds, v -> cfg.portalSeconds = v));

        TextFieldWidget cmd = new TextFieldWidget(textRenderer, lx, y + STEP * 3, COL, 20, Text.literal("Komenda"));
        cmd.setMaxLength(64);
        cmd.setText(cfg.homeCmd);
        cmd.setPlaceholder(Text.literal("§7komenda powrotu"));
        cmd.setTooltip(Tooltip.of(Text.literal("Komenda wykonywana po skopaniu obsydianu (bez /)")));
        cmd.setChangedListener(s -> cfg.homeCmd = s.startsWith("/") ? s.substring(1) : s);
        addDrawableChild(cmd);

        addDrawableChild(toggle(lx, y + STEP * 4, "HUD", "Mały status bota w rogu ekranu",
            () -> cfg.showHud, v -> cfg.showHud = v));

        // prawa kolumna
        addDrawableChild(toggle(rx, y, "Pętla /home + portal", "ON: po skopaniu idzie /home i do portalu.\nOFF: zatrzymuje się po skopaniu.",
            () -> cfg.loop, v -> cfg.loop = v));
        addDrawableChild(toggle(rx, y + STEP, "Stop przy niskim HP", "Wyłącza bota gdy zdrowie spadnie poniżej progu",
            () -> cfg.stopLowHp, v -> cfg.stopLowHp = v));
        addDrawableChild(new IntSlider(rx, y + STEP * 2, COL, "Próg HP", " ♥×½", 1, 19, () -> cfg.hpThreshold, v -> cfg.hpThreshold = v));
        addDrawableChild(toggle(rx, y + STEP * 3, "Stop gdy ekw. pełny", "Wyłącza bota gdy nie ma miejsca na obsydian",
            () -> cfg.stopFullInv, v -> cfg.stopFullInv = v));
        addDrawableChild(toggle(rx, y + STEP * 4, "Komunikaty na czacie", "Informacje o stanie bota na czacie",
            () -> cfg.chat, v -> cfg.chat = v));

        addDrawableChild(toggle(lx, y + STEP * 5, "Chroń ramki portali", "ON: nie kopie obsydianu przy portalu (tylko poza Netherem).\nW Netherze zawsze kopie wszystko.",
            () -> cfg.protectPortals, v -> cfg.protectPortals = v));

        // dol
        int fw = PW - 20;
        addDrawableChild(ButtonWidget.builder(startText(), b -> {
            if (ObsidianBotClient.enabled) ObsidianBotClient.stop(client, null);
            else ObsidianBotClient.start(client);
            close();
        }).dimensions(lx, y + STEP * 6 + 2, fw, 22).build());

        addDrawableChild(ButtonWidget.builder(Text.literal("Zamknij"), b -> close())
            .dimensions(lx, y + STEP * 7 + 6, fw, 20).build());
    }

    // ---------- rysowanie ----------
    @Override
    public void renderBackground(DrawContext ctx, int mx, int my, float delta) {
        super.renderBackground(ctx, mx, my, delta);
        int accent = ObsidianBotClient.enabled ? 0xFF2E8B57 : 0xFF7B4FBF;
        ctx.fill(left - 2, top - 2, left + PW + 2, top + PH + 2, accent);
        ctx.fill(left, top, left + PW, top + PH, 0xF0101018);
        ctx.fill(left, top, left + PW, top + 26, 0xFF1E1A2E);
        ctx.fill(left, top + 26, left + PW, top + 27, accent);
    }

    @Override
    public void render(DrawContext ctx, int mx, int my, float delta) {
        super.render(ctx, mx, my, delta);
        ctx.drawTextWithShadow(textRenderer, "§5§l⬛ §d§lObsidian Bot", left + 10, top + 9, 0xFFFFFF);
        String st = ObsidianBotClient.enabled ? "§a● AKTYWNY" : "§7● WYŁĄCZONY";
        ctx.drawTextWithShadow(textRenderer, st, left + PW - 10 - textRenderer.getWidth(st), top + 9, 0xFFFFFF);
        ctx.drawCenteredTextWithShadow(textRenderer,
            "§8Skopano: §7" + ObsidianBotClient.mined + " §8| Cykle: §7" + ObsidianBotClient.cycles
                + " §8| Klawisze zmienisz w Opcje > Sterowanie",
            width / 2, top + PH + 6, 0xFFFFFF);
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        // ta sama klawisz co otwiera menu (domyslnie M) zamyka je, chyba ze piszesz w polu tekstowym
        boolean typing = getFocused() instanceof TextFieldWidget tf && tf.isFocused();
        if (!typing && ObsidianBotClient.openKey.matchesKey(keyCode, scanCode)) { close(); return true; }
        return super.keyPressed(keyCode, scanCode, modifiers);
    }

    @Override public boolean shouldPause() { return false; }

    @Override public void removed() { ObsiConfig.save(); }
}
