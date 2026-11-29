package pl.obsibot;

import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.widget.TextFieldWidget;
import net.minecraft.item.ItemStack;
import net.minecraft.text.Text;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.IntConsumer;
import java.util.function.IntSupplier;
import java.util.function.Supplier;

/** Panel sterowania: pasek boczny z kategoriami, karty ustawień, wyszukiwarka, przewijanie. */
public class BotScreen extends Screen {
    private static final String[] TABS = {"Kopanie", "Kilof/jedzenie", "Bezpieczeństwo", "Inteligencja", "Ogólne"};
    private static final int[] TAB_COL = {0xFF8B5CF6, 0xFFF59E0B, 0xFFEF4444, 0xFF06B6D4, 0xFF94A3B8};

    private static final int SB = 116, ROWH = 32, CTRL = 116, TRACK = 62;
    private static final int BG = 0xF00D0D14, SIDE = 0xFF11111A, CARD = 0xFF1A1A27, CARD_H = 0xFF232336,
        INPUT = 0xFF0F0F17, TXT = 0xFFFFFFFF, MUTED = 0xFF8C8CA3, GREEN = 0xFF22C55E, RED = 0xFFEF4444,
        ACCENT = 0xFF8B5CF6, OFF = 0xFF3A3A4D, GOLD = 0xFFFACC15;

    private static int page = 0;

    private int left, top, W, H;
    private int vx, vy, vw, vh;                 // obszar listy ustawien
    private final List<Row> rows = new ArrayList<>();
    private String query = "";
    private int scroll = 0;
    private TextFieldWidget search, editor;
    private TextRow editRow;
    private Row dragRow;
    private int dragCx;
    private Row hoverRow;

    public BotScreen() { super(Text.literal("Obsidian Bot")); }

    // ======================================================================
    //  MODEL WIERSZY
    // ======================================================================
    private abstract class Row {
        final int tab; final String label, desc; float anim = -1f;
        Row(int tab, String label, String desc) { this.tab = tab; this.label = label; this.desc = desc; }
        int accent() { return TAB_COL[tab]; }
        abstract void draw(DrawContext ctx, int cx, int ry, int mx, int my);
        boolean click(int cx, int ry, double mx, double my) { return false; }
    }

    private class ToggleRow extends Row {
        final BooleanSupplier get; final Consumer<Boolean> set;
        ToggleRow(int tab, String label, String desc, BooleanSupplier get, Consumer<Boolean> set) {
            super(tab, label, desc); this.get = get; this.set = set;
        }
        @Override int accent() { return get.getAsBoolean() ? GREEN : OFF; }
        @Override void draw(DrawContext ctx, int cx, int ry, int mx, int my) {
            boolean on = get.getAsBoolean();
            if (anim < 0) anim = on ? 1f : 0f;
            anim += ((on ? 1f : 0f) - anim) * 0.3f;
            int tx = cx + CTRL - 32, ty = ry + (ROWH - 4 - 14) / 2;
            ctx.fill(tx, ty, tx + 32, ty + 14, lerp(OFF, GREEN, anim));
            int kx = tx + 2 + Math.round(16 * anim);
            ctx.fill(kx, ty + 2, kx + 12, ty + 12, 0xFFFFFFFF);
            String s = on ? "ON" : "OFF";
            ctx.drawTextWithShadow(textRenderer, s, tx - textRenderer.getWidth(s) - 6, ty + 3, on ? GREEN : MUTED);
        }
        @Override boolean click(int cx, int ry, double mx, double my) { set.accept(!get.getAsBoolean()); return true; }
    }

    private class SliderRow extends Row {
        final int min, max, step; final String unit, zero; final IntSupplier get; final IntConsumer set;
        SliderRow(int tab, String label, String desc, int min, int max, int step, String unit, String zero,
                  IntSupplier get, IntConsumer set) {
            super(tab, label, desc);
            this.min = min; this.max = max; this.step = step; this.unit = unit; this.zero = zero;
            this.get = get; this.set = set;
        }
        void apply(int cx, double mx) {
            double t = Math.max(0, Math.min(1, (mx - cx) / TRACK));
            int v = min + (int) Math.round(t * (max - min));
            v = Math.round((float) v / step) * step;
            set.accept(Math.max(min, Math.min(max, v)));
        }
        @Override void draw(DrawContext ctx, int cx, int ry, int mx, int my) {
            int v = get.getAsInt();
            float t = (v - min) / (float) (max - min);
            int ty = ry + (ROWH - 4) / 2 - 2;
            ctx.fill(cx, ty, cx + TRACK, ty + 4, INPUT);
            ctx.fill(cx, ty, cx + Math.round(TRACK * t), ty + 4, TAB_COL[tab]);
            int kx = cx + Math.round(TRACK * t) - 3;
            ctx.fill(kx, ty - 4, kx + 6, ty + 8, dragRow == this ? 0xFFFFFFFF : 0xFFD4D4E4);
            String vt = (zero != null && v == 0) ? zero : v + unit;
            ctx.drawTextWithShadow(textRenderer, vt, cx + TRACK + 8, ry + (ROWH - 4) / 2 - 4, GOLD);
        }
        @Override boolean click(int cx, int ry, double mx, double my) {
            if (mx < cx - 4 || mx > cx + TRACK + 4) return false;
            apply(cx, mx);
            return true;
        }
    }

    private class TextRow extends Row {
        final String placeholder; final Supplier<String> get; final Consumer<String> set;
        TextRow(int tab, String label, String desc, String placeholder, Supplier<String> get, Consumer<String> set) {
            super(tab, label, desc); this.placeholder = placeholder; this.get = get; this.set = set;
        }
        @Override void draw(DrawContext ctx, int cx, int ry, int mx, int my) {
            if (editRow == this) return;
            int by = ry + (ROWH - 4 - 18) / 2;
            boolean hov = mx >= cx && mx < cx + CTRL && my >= by && my < by + 18;
            ctx.fill(cx, by, cx + CTRL, by + 18, INPUT);
            ctx.drawBorder(cx, by, CTRL, 18, hov ? ACCENT : OFF);
            String t = get.get();
            boolean empty = t == null || t.isEmpty();
            ctx.drawTextWithShadow(textRenderer, textRenderer.trimToWidth(empty ? placeholder : t, CTRL - 12),
                cx + 6, by + 5, empty ? MUTED : TXT);
        }
        @Override boolean click(int cx, int ry, double mx, double my) {
            if (mx < cx || mx > cx + CTRL) return false;
            startEdit(this, cx, ry + (ROWH - 4 - 18) / 2);
            return true;
        }
    }

    private class ActionRow extends Row {
        final String button; final Runnable action;
        ActionRow(int tab, String label, String desc, String button, Runnable action) {
            super(tab, label, desc); this.button = button; this.action = action;
        }
        @Override int accent() { return RED; }
        @Override void draw(DrawContext ctx, int cx, int ry, int mx, int my) {
            int bx = cx + CTRL - 84, by = ry + (ROWH - 4 - 18) / 2;
            boolean hov = mx >= bx && mx < bx + 84 && my >= by && my < by + 18;
            ctx.fill(bx, by, bx + 84, by + 18, hov ? 0xFFB91C1C : 0xFF7F1D1D);
            ctx.drawCenteredTextWithShadow(textRenderer, button, bx + 42, by + 5, TXT);
        }
        @Override boolean click(int cx, int ry, double mx, double my) {
            int bx = cx + CTRL - 84;
            if (mx < bx || mx > bx + 84) return false;
            action.run();
            return true;
        }
    }

    // ======================================================================
    //  USTAWIENIA
    // ======================================================================
    private void buildRows() {
        rows.clear();
        ObsiConfig c = ObsiConfig.I;

        // --- 0: Kopanie ---
        rows.add(new SliderRow(0, "Zasięg kopania", "Obsydian w promieniu od Ciebie", 1, 10, 1, " bl.", null, () -> c.range, v -> c.range = v));
        rows.add(new SliderRow(0, "Limit bloków", "Stop po tylu blokach (∞ = bez limitu)", 0, 2000, 10, "", "∞", () -> c.mineLimit, v -> c.mineLimit = v));
        rows.add(new SliderRow(0, "Czekaj przed /home", "Sekundy bez obsydianu, zanim wróci", 1, 10, 1, " s", null, () -> c.idleSeconds, v -> c.idleSeconds = v));
        rows.add(new SliderRow(0, "Czas w portalu", "Maks. czekanie na teleport portalem", 5, 30, 1, " s", null, () -> c.portalSeconds, v -> c.portalSeconds = v));
        rows.add(new ToggleRow(0, "Pętla /home + portal", "Po skopaniu wraca i zaczyna od nowa", () -> c.loop, v -> c.loop = v));
        rows.add(new SliderRow(0, "Limit czasu", "Zatrzymaj bota po tylu minutach (∞ = bez limitu)", 0, 240, 5, " min", "∞", () -> c.runMinutes, v -> c.runMinutes = v));
        rows.add(new ToggleRow(0, "Kop drogę do obsydianu", "Niszczy bloki, które zasłaniają obsydian lub drogę", () -> c.digThrough, v -> c.digThrough = v));
        rows.add(new ToggleRow(0, "Kop do ukrytego obsydianu", "Celuje też w obsydian zasypany w skale (kopie tunel)", () -> c.digBuried, v -> c.digBuried = v));
        rows.add(new ToggleRow(0, "Chroń ramki portali", "Nie kopie portali (poza Netherem)", () -> c.protectPortals, v -> c.protectPortals = v));
        rows.add(new TextRow(0, "Komenda powrotu", "Wykonywana po skopaniu (bez /)", "home",
            () -> c.homeCmd, v -> c.homeCmd = v.startsWith("/") ? v.substring(1) : v));

        // --- 1: Kilof / jedzenie ---
        rows.add(new ToggleRow(1, "Anty-zniszczenie kilofa", "Zmienia kilof, zanim się zniszczy", () -> c.antiBreak, v -> c.antiBreak = v));
        rows.add(new SliderRow(1, "Próg wytrzymałości", "Zmień kilof poniżej tylu użyć", 5, 200, 1, " uż.", null, () -> c.minDurability, v -> c.minDurability = v));
        rows.add(new ToggleRow(1, "Stop gdy brak kilofa", "OFF = kopie najzdrowszym z słabych", () -> c.stopNoPickaxe, v -> c.stopNoPickaxe = v));
        rows.add(new ToggleRow(1, "Auto-jedzenie", "Je jedzenie z paska (bez toksycznego)", () -> c.autoEat, v -> c.autoEat = v));
        rows.add(new SliderRow(1, "Jedz gdy głód ≤", "Próg głodu (z 20)", 1, 19, 1, "/20", null, () -> c.eatBelow, v -> c.eatBelow = v));

        // --- 2: Bezpieczeństwo ---
        rows.add(new ToggleRow(2, "Wyloguj gdy gracz", "Rozłącza, gdy zobaczysz obcego", () -> c.logoutOnPlayer, v -> c.logoutOnPlayer = v));
        rows.add(new SliderRow(2, "Promień wylogowania", "Odległość wykrycia gracza", 5, 128, 1, " bl.", null, () -> c.logoutRadius, v -> c.logoutRadius = v));
        rows.add(new TextRow(2, "Przyjaciele", "Nicki po przecinku - ignorowani", "nick1,nick2", () -> c.friends, v -> c.friends = v));
        rows.add(new ToggleRow(2, "Stop: gracz blisko", "Zatrzymuje bota, gdy ktoś podejdzie", () -> c.stopNearPlayer, v -> c.stopNearPlayer = v));
        rows.add(new SliderRow(2, "Promień zatrzymania", "Odległość wykrycia gracza", 5, 50, 1, " bl.", null, () -> c.nearRadius, v -> c.nearRadius = v));
        rows.add(new ToggleRow(2, "Stop przy niskim HP", "Wyłącza bota poniżej progu zdrowia", () -> c.stopLowHp, v -> c.stopLowHp = v));
        rows.add(new SliderRow(2, "Próg HP", "W połówkach serc (2 = 1 serce)", 1, 19, 1, " HP", null, () -> c.hpThreshold, v -> c.hpThreshold = v));
        rows.add(new ToggleRow(2, "Stop przy obrażeniach", "Gdy ktoś Cię atakuje lub tracisz HP", () -> c.stopOnDamage, v -> c.stopOnDamage = v));
        rows.add(new SliderRow(2, "Min. obrażenia do stopu", "Stop, gdy w krótkim czasie stracisz tyle HP lub więcej", 1, 19, 1, " HP", null, () -> c.damageThreshold, v -> c.damageThreshold = v));
        rows.add(new ToggleRow(2, "Wyloguj przy niskim HP", "Rozłącza, gdy HP spadnie do progu poniżej", () -> c.logoutOnLowHp, v -> c.logoutOnLowHp = v));
        rows.add(new SliderRow(2, "Próg HP wylogowania", "W połówkach serc (2 = 1 serce)", 1, 19, 1, " HP", null, () -> c.logoutHp, v -> c.logoutHp = v));
        rows.add(new ToggleRow(2, "Wyloguj po awaryjnym stopie", "Rozłącza, gdy bot sam się zatrzyma z powodu zagrożenia", () -> c.logoutOnStop, v -> c.logoutOnStop = v));
        rows.add(new ToggleRow(2, "Stop w lawie", "Zatrzymuje bota, gdy wejdziesz w lawę", () -> c.stopInLava, v -> c.stopInLava = v));
        rows.add(new ToggleRow(2, "Ucieczka komendą powrotu", "Przy niskim HP, obrażeniach lub graczu wysyła /home", () -> c.escapeHome, v -> c.escapeHome = v));
        rows.add(new ToggleRow(2, "Stop: ekwipunek pełny", "Wyłącza bota, gdy brak miejsca", () -> c.stopFullInv, v -> c.stopFullInv = v));

        // --- 3: Inteligencja ---
        rows.add(new ToggleRow(3, "Zbieraj obsydian", "Podnosi wypadnięty obsydian", () -> c.collectDrops, v -> c.collectDrops = v));
        rows.add(new SliderRow(3, "Zasięg zbierania", "Jak daleko szuka przedmiotów", 3, 16, 1, " bl.", null, () -> c.collectRadius, v -> c.collectRadius = v));
        rows.add(new ToggleRow(3, "Unikaj lawy i dziur", "Omija lawę, ogień, magmę, przepaści", () -> c.avoidHazards, v -> c.avoidHazards = v));
        rows.add(new ToggleRow(3, "Pomijaj zasłonięte", "Kopie tylko bloki, które widzi", () -> c.smartLos, v -> c.smartLos = v));
        rows.add(new SliderRow(3, "Czekaj na blok", "Po ilu sek. pominąć zasłonięty", 1, 10, 1, " s", null, () -> c.blockedSeconds, v -> c.blockedSeconds = v));
        rows.add(new ToggleRow(3, "Płynny obrót kamery", "Kamera obraca się łagodnie zamiast skakać", () -> c.smoothAim, v -> c.smoothAim = v));
        rows.add(new SliderRow(3, "Szybkość obrotu", "Maks. obrót kamery na tick (mniej = płynniej)", 5, 90, 5, " °", null, () -> c.aimSpeed, v -> c.aimSpeed = v));
        rows.add(new ToggleRow(3, "Buduj filar w górę", "Stawia bloki pod sobą, gdy obsydian jest wyżej (bloki na pasku)", () -> c.buildUp, v -> c.buildUp = v));
        rows.add(new SliderRow(3, "Maks. wysokość filaru", "Ile bloków w górę może maksymalnie postawić", 1, 15, 1, " bl.", null, () -> c.buildHeight, v -> c.buildHeight = v));
        rows.add(new ToggleRow(3, "Buduj mosty nad dziurami", "Stawia blok zamiast omijać przepaść (bloki na pasku)", () -> c.buildBridge, v -> c.buildBridge = v));
        rows.add(new ToggleRow(3, "Wyrzucaj śmieci", "Wyrzuca netherrack, cobble itp. gdy ekwipunek się zapełnia", () -> c.dropJunk, v -> c.dropJunk = v));

        // --- 4: Ogólne ---
        rows.add(new ToggleRow(4, "Pokaż HUD", "Mały status bota w rogu ekranu", () -> c.showHud, v -> c.showHud = v));
        rows.add(new ToggleRow(4, "Komunikaty na czacie", "Informacje o stanie bota", () -> c.chat, v -> c.chat = v));
        rows.add(new ToggleRow(4, "Dźwięk alarmu", "Sygnał, gdy bot sam się zatrzyma", () -> c.alertSound, v -> c.alertSound = v));
        rows.add(new ToggleRow(4, "Statystyki na HUD", "Pokazuje tempo kopania na godzinę i czas pracy", () -> c.hudStats, v -> c.hudStats = v));
        rows.add(new ActionRow(4, "Przywróć domyślne", "Resetuje wszystkie ustawienia", "Reset", () -> {
            ObsiConfig.I = new ObsiConfig();
            ObsiConfig.save();
            clearAndInit();
        }));
    }

    private List<Row> visible() {
        List<Row> out = new ArrayList<>();
        String q = query.trim().toLowerCase(Locale.ROOT);
        for (Row r : rows) {
            if (q.isEmpty()) { if (r.tab == page) out.add(r); }
            else if ((r.label + " " + r.desc + " " + TABS[r.tab]).toLowerCase(Locale.ROOT).contains(q)) out.add(r);
        }
        return out;
    }

    // ======================================================================
    //  INIT
    // ======================================================================
    @Override
    protected void init() {
        W = Math.min(430, width - 16);
        H = Math.min(244, height - 16);
        left = (width - W) / 2;
        top = (height - H) / 2;
        vx = left + SB + 8; vy = top + 40; vw = W - SB - 16 - 6; vh = H - 40 - 18;
        buildRows();
        editRow = null; dragRow = null;

        search = new TextFieldWidget(textRenderer, left + W - 134, top + 9, 124, 18, Text.literal("Szukaj"));
        search.setMaxLength(32);
        search.setText(query);
        search.setPlaceholder(Text.literal("Szukaj ustawień..."));
        search.setChangedListener(s -> { query = s; scroll = 0; hideEditor(); });
        addDrawableChild(search);

        editor = new TextFieldWidget(textRenderer, 0, 0, CTRL, 18, Text.literal("Edycja"));
        editor.setMaxLength(200);
        editor.visible = false;
        editor.setChangedListener(s -> { if (editRow != null) editRow.set.accept(s); });
        addDrawableChild(editor);
    }

    private void startEdit(TextRow r, int cx, int by) {
        editor.setPosition(cx, by);
        editor.setText(r.get.get() == null ? "" : r.get.get());
        editor.setPlaceholder(Text.literal(r.placeholder));
        editRow = r;
        editor.visible = true;
        editor.setFocused(true);
        setFocused(editor);
    }

    private void hideEditor() {
        if (editor == null) return;
        editor.visible = false;
        editor.setFocused(false);
        editRow = null;
    }

    // ======================================================================
    //  RYSOWANIE
    // ======================================================================
    private static int lerp(int a, int b, float t) {
        int r = (int) (((a >> 16) & 255) * (1 - t) + ((b >> 16) & 255) * t);
        int g = (int) (((a >> 8) & 255) * (1 - t) + ((b >> 8) & 255) * t);
        int bl = (int) ((a & 255) * (1 - t) + (b & 255) * t);
        return 0xFF000000 | (r << 16) | (g << 8) | bl;
    }

    private int maxScroll(int n) { return Math.max(0, n * ROWH - vh); }

    @Override
    public void renderBackground(DrawContext ctx, int mx, int my, float delta) {
        super.renderBackground(ctx, mx, my, delta);
        boolean on = ObsidianBotClient.enabled;
        hoverRow = null;

        // okno
        ctx.fill(left - 1, top - 1, left + W + 1, top + H + 1, on ? GREEN : ACCENT);
        ctx.fill(left, top, left + W, top + H, BG);

        // pasek boczny
        ctx.fill(left, top, left + SB, top + H, SIDE);
        ctx.fill(left + SB, top, left + SB + 1, top + H, 0xFF222233);
        ctx.fill(left + 10, top + 11, left + 24, top + 25, ACCENT);
        ctx.fill(left + 13, top + 14, left + 21, top + 22, 0xFF2A1A4A);
        ctx.drawTextWithShadow(textRenderer, "§lOBSI§d§lBOT", left + 30, top + 10, TXT);
        ctx.drawTextWithShadow(textRenderer, "v1.3.0", left + 30, top + 21, 0xFF55556B);

        boolean searching = !query.isBlank();
        for (int i = 0; i < TABS.length; i++) {
            int ty = top + 42 + i * 22;
            boolean sel = i == page && !searching;
            boolean hov = mx >= left + 6 && mx < left + SB - 6 && my >= ty && my < ty + 20;
            if (sel) ctx.fill(left + 6, ty, left + SB - 6, ty + 20, 0xFF1E1E30);
            else if (hov) ctx.fill(left + 6, ty, left + SB - 6, ty + 20, 0xFF171724);
            if (sel) ctx.fill(left + 6, ty, left + 9, ty + 20, TAB_COL[i]);
            ctx.fill(left + 16, ty + 7, left + 22, ty + 13, TAB_COL[i]);
            ctx.drawTextWithShadow(textRenderer, TABS[i], left + 28, ty + 6, sel ? TXT : MUTED);
        }

        // karta statusu
        int sy = top + 158;
        ctx.fill(left + 6, sy, left + SB - 6, sy + 54, CARD);
        ctx.fill(left + 6, sy, left + 8, sy + 54, on ? GREEN : OFF);
        int tw = SB - 28;
        ctx.drawTextWithShadow(textRenderer, on ? "● AKTYWNY" : "● WYŁĄCZONY", left + 13, sy + 5, on ? GREEN : MUTED);
        ctx.drawTextWithShadow(textRenderer, textRenderer.trimToWidth("Stan: " + (on ? ObsidianBotClient.state.label : "—"), tw), left + 13, sy + 15, MUTED);
        ctx.drawTextWithShadow(textRenderer, "Skopano: " + ObsidianBotClient.mined, left + 13, sy + 25, MUTED);
        ctx.drawTextWithShadow(textRenderer, "Cykle: " + ObsidianBotClient.cycles, left + 13, sy + 35, MUTED);
        String pk = "—";
        if (client != null && client.player != null) {
            ItemStack hs = client.player.getMainHandStack();
            if (ObsidianBotClient.isPick(hs)) pk = ObsidianBotClient.durLeft(hs) + "/" + hs.getMaxDamage();
        }
        ctx.drawTextWithShadow(textRenderer, textRenderer.trimToWidth("Kilof: " + pk, tw), left + 13, sy + 45, MUTED);

        // przycisk START / STOP
        int bx = left + 6, by = top + H - 26, bw = SB - 12;
        boolean bh = mx >= bx && mx < bx + bw && my >= by && my < by + 20;
        int base = on ? RED : GREEN;
        ctx.fill(bx, by, bx + bw, by + 20, bh ? lerp(base, 0xFFFFFFFF, 0.18f) : base);
        ctx.drawCenteredTextWithShadow(textRenderer, on ? "■ ZATRZYMAJ" : "▶ START", bx + bw / 2, by + 6, TXT);

        // naglowek
        String title = searching ? "Wyniki wyszukiwania" : TABS[page];
        ctx.drawTextWithShadow(textRenderer, "§l" + title, left + SB + 12, top + 14, TXT);
        ctx.fill(left + SB + 1, top + 36, left + W, top + 37, 0xFF222233);

        // lista ustawien
        List<Row> list = visible();
        scroll = Math.max(0, Math.min(maxScroll(list.size()), scroll));
        ctx.enableScissor(vx - 2, vy, vx + vw + 4, vy + vh);
        for (int i = 0; i < list.size(); i++) {
            int ry = vy + i * ROWH - scroll;
            if (ry + ROWH < vy || ry > vy + vh) continue;
            drawRow(ctx, list.get(i), vx, ry, vw, mx, my);
        }
        if (list.isEmpty()) {
            ctx.drawCenteredTextWithShadow(textRenderer, "Brak wyników", vx + vw / 2, vy + 30, MUTED);
        }
        ctx.disableScissor();

        // pasek przewijania
        int max = maxScroll(list.size());
        if (max > 0) {
            int sx = left + W - 6;
            ctx.fill(sx, vy, sx + 3, vy + vh, INPUT);
            int th = Math.max(16, vh * vh / (list.size() * ROWH));
            int tyy = vy + (int) ((vh - th) * (scroll / (float) max));
            ctx.fill(sx, tyy, sx + 3, tyy + th, TAB_COL[Math.min(page, TAB_COL.length - 1)]);
        }

        // stopka: pelny opis ustawienia pod kursorem
        ctx.fill(left + SB + 1, top + H - 18, left + W, top + H, 0xFF0F0F17);
        String foot = hoverRow != null ? hoverRow.label + ": " + hoverRow.desc
            : "Kółko myszy: przewijanie  •  Klawisz M: zamknij";
        ctx.drawTextWithShadow(textRenderer, textRenderer.trimToWidth(foot, W - SB - 16), left + SB + 8, top + H - 13,
            hoverRow != null ? TXT : 0xFF55556B);
    }

    private void drawRow(DrawContext ctx, Row r, int x, int y, int w, int mx, int my) {
        boolean hov = mx >= x && mx < x + w && my >= y && my < y + ROWH - 4 && my >= vy && my < vy + vh;
        ctx.fill(x, y, x + w, y + ROWH - 4, hov ? CARD_H : CARD);
        ctx.fill(x, y, x + 2, y + ROWH - 4, r.accent());
        ctx.drawTextWithShadow(textRenderer, r.label, x + 9, y + 5, TXT);
        String d = query.isBlank() ? r.desc : TABS[r.tab] + " > " + r.desc;
        ctx.drawTextWithShadow(textRenderer, textRenderer.trimToWidth(d, w - CTRL - 24), x + 9, y + 16, MUTED);
        r.draw(ctx, x + w - CTRL - 8, y, mx, my);
        if (hov) hoverRow = r;
    }

    // ======================================================================
    //  MYSZ / KLAWIATURA
    // ======================================================================
    @Override
    public boolean mouseClicked(double mx, double my, int button) {
        if (editor.visible && !editor.isMouseOver(mx, my)) hideEditor();
        if (button == 0) {
            // zakladki
            for (int i = 0; i < TABS.length; i++) {
                int ty = top + 42 + i * 22;
                if (mx >= left + 6 && mx < left + SB - 6 && my >= ty && my < ty + 20) {
                    page = i; scroll = 0; hideEditor();
                    if (!query.isEmpty()) search.setText("");
                    return true;
                }
            }
            // START / STOP
            int bx = left + 6, by = top + H - 26, bw = SB - 12;
            if (mx >= bx && mx < bx + bw && my >= by && my < by + 20) {
                if (ObsidianBotClient.enabled) ObsidianBotClient.stop(client, "Wyłączono z menu");
                else ObsidianBotClient.start(client);
                close();
                return true;
            }
            // wiersze
            if (mx >= vx && mx < vx + vw && my >= vy && my < vy + vh) {
                List<Row> list = visible();
                int rel = (int) my - vy + scroll;
                int idx = rel / ROWH;
                if (idx >= 0 && idx < list.size() && rel % ROWH < ROWH - 4) {
                    Row r = list.get(idx);
                    int cx = vx + vw - CTRL - 8;
                    int ry = vy + idx * ROWH - scroll;
                    if (r.click(cx, ry, mx, my)) {
                        if (r instanceof SliderRow) { dragRow = r; dragCx = cx; }
                        return true;
                    }
                }
            }
        }
        return super.mouseClicked(mx, my, button);
    }

    @Override
    public boolean mouseDragged(double mx, double my, int button, double dx, double dy) {
        if (dragRow instanceof SliderRow s) { s.apply(dragCx, mx); return true; }
        return super.mouseDragged(mx, my, button, dx, dy);
    }

    @Override
    public boolean mouseReleased(double mx, double my, int button) {
        dragRow = null;
        return super.mouseReleased(mx, my, button);
    }

    @Override
    public boolean mouseScrolled(double mx, double my, double h, double v) {
        int max = maxScroll(visible().size());
        scroll = Math.max(0, Math.min(max, scroll - (int) (v * 22)));
        hideEditor();
        return true;
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        boolean typing = getFocused() instanceof TextFieldWidget tf && tf.isFocused();
        if (!typing && ObsidianBotClient.openKey.matchesKey(keyCode, scanCode)) { close(); return true; }
        return super.keyPressed(keyCode, scanCode, modifiers);
    }

    @Override public boolean shouldPause() { return false; }

    @Override public void removed() { ObsiConfig.save(); }
}
