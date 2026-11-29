package pl.obsibot;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.rendering.v1.HudRenderCallback;
import net.minecraft.block.Blocks;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.ingame.HandledScreen;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.client.option.KeyBinding;
import net.minecraft.component.DataComponentTypes;
import net.minecraft.entity.ItemEntity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.entity.player.PlayerInventory;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.registry.Registries;
import net.minecraft.registry.RegistryKey;
import net.minecraft.screen.ScreenHandler;
import net.minecraft.screen.slot.Slot;
import net.minecraft.screen.slot.SlotActionType;
import net.minecraft.sound.SoundEvents;
import net.minecraft.text.Text;
import net.minecraft.util.Hand;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.hit.HitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.RaycastContext;
import net.minecraft.world.World;
import org.lwjgl.glfw.GLFW;

import java.util.HashSet;
import java.util.Locale;
import java.util.Set;

public class ObsidianBotClient implements ClientModInitializer {
    public static boolean enabled = false;
    public static int mined = 0, cycles = 0;

    enum State {
        MINING("Kopanie"), HOME_SENT("Wysłano /home"), MENU_CLICKED("Teleport z menu"),
        PORTAL_WALK("Idę do portalu"), PORTAL_WAIT("Czekam w portalu");
        final String label;
        State(String l) { label = l; }
    }

    static State state = State.MINING;
    static int timer = 0, idle = 0, stuck = 0;
    static int minedRun = 0, blocked = 0, collectTicks = 0;
    static int eatTimer = 0, eatCooldown = 0, eatSlot = -1;
    static boolean eating = false;
    static float lastHp = -1f, dmgWindow = 0f;
    static int dmgTicks = 0;
    static long startMs = 0;
    static boolean logoutDone = false;
    static BlockPos target = null;
    static final Set<BlockPos> skip = new HashSet<>();
    static RegistryKey<World> lastDim;
    static Vec3d homePos;
    static KeyBinding openKey, toggleKey;

    @Override
    public void onInitializeClient() {
        ObsiConfig.load();
        // Oba klawisze mozna przebindowac w Opcje > Sterowanie > Obsidian Bot
        openKey = KeyBindingHelper.registerKeyBinding(
            new KeyBinding("key.obsibot.open", GLFW.GLFW_KEY_M, "category.obsibot"));
        toggleKey = KeyBindingHelper.registerKeyBinding(
            new KeyBinding("key.obsibot.toggle", GLFW.GLFW_KEY_K, "category.obsibot"));
        ClientTickEvents.END_CLIENT_TICK.register(ObsidianBotClient::tick);
        ClientPlayConnectionEvents.DISCONNECT.register((h, c) -> stop(c, null));
        HudRenderCallback.EVENT.register(ObsidianBotClient::hud);
    }

    // ---------- POMOCNICZE (uzywane tez przez BotScreen) ----------
    public static boolean isPick(ItemStack s) {
        return s != null && !s.isEmpty()
            && Registries.ITEM.getId(s.getItem()).getPath().endsWith("_pickaxe");
    }

    public static int durLeft(ItemStack s) {
        return s.isDamageable() ? s.getMaxDamage() - s.getDamage() : 9999;
    }

    // ---------- STEROWANIE ----------
    public static void start(MinecraftClient c) {
        enabled = true; state = State.MINING; idle = 0; stuck = 0; target = null; skip.clear();
        minedRun = 0; blocked = 0; collectTicks = 0; eating = false; eatCooldown = 0; lastHp = -1f;
        dmgWindow = 0f; dmgTicks = 0; startMs = System.currentTimeMillis(); logoutDone = false;
        info(c, "§aWłączono.");
    }

    public static void stop(MinecraftClient c, String reason) {
        boolean was = enabled;
        enabled = false;
        eating = false;
        if (c != null && c.options != null) releaseKeys(c);
        if ("Wyłączono z menu".equals(reason)) reason = null;
        if (reason != null) {
            warn(c, reason);
            if (was && ObsiConfig.I.alertSound && c != null && c.player != null)
                c.player.playSound(SoundEvents.ENTITY_EXPERIENCE_ORB_PICKUP, 1.0f, 0.5f);
            if (was && ObsiConfig.I.logoutOnStop) disconnect(c, reason);
        } else if (was) info(c, "§cWyłączono.");
    }

    static void disconnect(MinecraftClient c, String why) {
        if (logoutDone || c == null || c.player == null || c.player.networkHandler == null) return;
        logoutDone = true;
        c.player.networkHandler.getConnection().disconnect(Text.literal("ObsiBot: " + why));
    }

    public static void toggle(MinecraftClient c) {
        if (enabled) stop(c, null); else start(c);
    }

    static void releaseKeys(MinecraftClient c) {
        c.options.forwardKey.setPressed(false);
        c.options.jumpKey.setPressed(false);
        c.options.useKey.setPressed(false);
    }

    static void info(MinecraftClient c, String s) {
        if (ObsiConfig.I.chat && c != null && c.player != null)
            c.player.sendMessage(Text.literal("§8[§6ObsiBot§8] §7" + s), false);
    }

    static void warn(MinecraftClient c, String s) {
        if (c != null && c.player != null)
            c.player.sendMessage(Text.literal("§8[§6ObsiBot§8] §c" + s), false);
    }

    // ---------- HUD ----------
    static void hud(DrawContext ctx, net.minecraft.client.render.RenderTickCounter tc) {
        MinecraftClient c = MinecraftClient.getInstance();
        if (!ObsiConfig.I.showHud || c.player == null || c.options.hudHidden) return;
        int x = 6, y = 6, w = 150, h = 40;
        ctx.fill(x - 1, y - 1, x + w + 1, y + h + 1, enabled ? 0xFF2E8B57 : 0xFF555555);
        ctx.fill(x, y, x + w, y + h, 0xB0101018);
        ctx.drawTextWithShadow(c.textRenderer,
            "§6§lObsiBot §8| " + (enabled ? "§a● ON" : "§7● OFF"), x + 5, y + 4, 0xFFFFFF);
        ctx.drawTextWithShadow(c.textRenderer,
            "§7Stan: §f" + (enabled ? state.label : "—"), x + 5, y + 16, 0xFFFFFF);
        ctx.drawTextWithShadow(c.textRenderer,
            "§7Skopano: §f" + mined + " §8| §7Cykle: §f" + cycles, x + 5, y + 28, 0xFFFFFF);
    }

    // ---------- TICK ----------
    static void tick(MinecraftClient c) {
        while (toggleKey.wasPressed()) if (c.player != null) toggle(c);
        while (openKey.wasPressed()) if (c.currentScreen == null) c.setScreen(new BotScreen());

        if (!enabled || c.player == null || c.world == null || c.interactionManager == null) return;
        if (c.currentScreen instanceof BotScreen) { releaseKeys(c); return; }

        ObsiConfig cfg = ObsiConfig.I;

        // --- bezpieczenstwo ---
        float hp = c.player.getHealth();
        if (lastHp >= 0f && hp < lastHp - 0.01f) { dmgWindow += lastHp - hp; dmgTicks = 0; }
        else if (++dmgTicks > 60) dmgWindow = 0f;
        lastHp = hp;
        if (cfg.runMinutes > 0 && System.currentTimeMillis() - startMs > cfg.runMinutes * 60000L) {
            stop(c, "Upłynął limit czasu (" + cfg.runMinutes + " min)."); return;
        }
        if (cfg.logoutOnLowHp && hp <= cfg.logoutHp) {
            stop(c, "Bardzo niskie HP (" + (int) hp + "). Wylogowano.");
            disconnect(c, "bardzo niskie HP"); return;
        }
        if (cfg.stopOnDamage && dmgWindow >= cfg.damageThreshold) {
            float lost = dmgWindow; dmgWindow = 0f;
            stop(c, "Duże obrażenia (-" + (int) lost + " HP). Zatrzymano."); return;
        }
        if (cfg.stopLowHp && hp <= cfg.hpThreshold) {
            stop(c, "Niskie zdrowie (" + (int) hp + "). Zatrzymano."); return;
        }
        if (cfg.logoutOnPlayer) {
            PlayerEntity o = stranger(c, cfg.logoutRadius);
            if (o != null) {
                String n = o.getName().getString();
                stop(c, "Gracz " + n + " w pobliżu. Wylogowano.");
                disconnect(c, "gracz " + n + " w pobliżu");
                return;
            }
        }
        if (cfg.stopNearPlayer) {
            PlayerEntity o = stranger(c, cfg.nearRadius);
            if (o != null) { stop(c, "Gracz " + o.getName().getString() + " blisko. Zatrzymano."); return; }
        }
        if (cfg.stopFullInv && state == State.MINING && inventoryFull(c.player.getInventory())) {
            stop(c, "Ekwipunek pełny. Zatrzymano."); return;
        }

        // --- jedzenie (tylko podczas kopania) ---
        if (eatCooldown > 0) eatCooldown--;
        if (state == State.MINING && handleEating(c, cfg)) return;

        switch (state) {
            case MINING -> mine(c);
            case HOME_SENT -> homeSent(c);
            case MENU_CLICKED -> { if (++timer > 50) { state = State.PORTAL_WALK; timer = 0; } }
            case PORTAL_WALK -> portalWalk(c);
            case PORTAL_WAIT -> portalWait(c);
        }
    }

    static boolean inventoryFull(PlayerInventory inv) {
        for (int i = 0; i < 36; i++) {
            ItemStack s = inv.getStack(i);
            if (s.isEmpty()) return false;
            if (s.isOf(Items.OBSIDIAN) && s.getCount() < s.getMaxCount()) return false;
        }
        return true;
    }

    static PlayerEntity stranger(MinecraftClient c, int radius) {
        Set<String> fr = new HashSet<>();
        for (String f : ObsiConfig.I.friends.split(",")) {
            String t = f.trim().toLowerCase(Locale.ROOT);
            if (!t.isEmpty()) fr.add(t);
        }
        for (PlayerEntity o : c.world.getPlayers()) {
            if (o == c.player) continue;
            if (fr.contains(o.getName().getString().toLowerCase(Locale.ROOT))) continue;
            if (o.squaredDistanceTo(c.player) <= (double) radius * radius) return o;
        }
        return null;
    }

    // ---------- JEDZENIE ----------
    static boolean isFood(ItemStack s) {
        if (s == null || s.isEmpty() || !s.contains(DataComponentTypes.FOOD)) return false;
        String id = Registries.ITEM.getId(s.getItem()).getPath();
        switch (id) {
            case "rotten_flesh", "poisonous_potato", "pufferfish", "spider_eye",
                 "suspicious_stew", "chorus_fruit", "enchanted_golden_apple":
                return false;
            default:
                return true;
        }
    }

    static int findFood(MinecraftClient c) {
        PlayerInventory inv = c.player.getInventory();
        for (int i = 0; i < 9; i++) if (isFood(inv.getStack(i))) return i;
        return -1;
    }

    static void stopEating(MinecraftClient c) {
        eating = false;
        eatCooldown = 60;
        c.options.useKey.setPressed(false);
    }

    /** true = bot teraz je i nie powinien kopac w tym ticku */
    static boolean handleEating(MinecraftClient c, ObsiConfig cfg) {
        if (!cfg.autoEat) {
            if (eating) stopEating(c);
            return false;
        }
        int food = c.player.getHungerManager().getFoodLevel();
        if (!eating) {
            if (eatCooldown > 0 || food > cfg.eatBelow) return false;
            int slot = findFood(c);
            if (slot < 0) return false;
            eating = true; eatSlot = slot; eatTimer = 0;
            releaseKeys(c);
        }
        eatTimer++;
        if (food > cfg.eatBelow || food >= 20 || eatTimer > 120
            || !isFood(c.player.getInventory().getStack(eatSlot))) {
            stopEating(c);
            return false;
        }
        c.player.getInventory().selectedSlot = eatSlot;
        c.options.useKey.setPressed(true);
        return true;
    }

    // ---------- KOPANIE ----------
    static boolean nearPortal(MinecraftClient c, BlockPos p) {
        for (int x = -1; x <= 1; x++) for (int y = -1; y <= 1; y++) for (int z = -1; z <= 1; z++)
            if (c.world.getBlockState(p.add(x, y, z)).isOf(Blocks.NETHER_PORTAL)) return true;
        return false;
    }

    static boolean exposed(MinecraftClient c, BlockPos p) {
        for (Direction d : Direction.values())
            if (!c.world.getBlockState(p.offset(d)).isOpaque()) return true;
        return false;
    }

    static BlockPos findTarget(MinecraftClient c) {
        int range = ObsiConfig.I.range;
        ClientPlayerEntity p = c.player;
        BlockPos o = p.getBlockPos();
        BlockPos best = null; double bd = Double.MAX_VALUE;
        boolean protect = ObsiConfig.I.protectPortals && !c.world.getRegistryKey().equals(World.NETHER);
        for (int x = -range; x <= range; x++) for (int y = -range; y <= range; y++) for (int z = -range; z <= range; z++) {
            BlockPos b = o.add(x, y, z);
            if (!c.world.getBlockState(b).isOf(Blocks.OBSIDIAN)) continue;
            double d = p.getPos().distanceTo(Vec3d.ofCenter(b));
            if (d > range || d >= bd || skip.contains(b)) continue;
            if (!exposed(c, b)) continue;
            if (protect && nearPortal(c, b)) continue; // ramka portalu (poza Netherem)
            best = b; bd = d;
        }
        return best;
    }

    static boolean okPick(ItemStack s, ObsiConfig cfg) {
        return isPick(s) && (!cfg.antiBreak || durLeft(s) >= cfg.minDurability);
    }

    static boolean equipPickaxe(MinecraftClient c) {
        ObsiConfig cfg = ObsiConfig.I;
        PlayerInventory inv = c.player.getInventory();
        // aktualny kilof jest ok - zostaw
        if (okPick(inv.getStack(inv.selectedSlot), cfg)) return true;
        int best = -1, bestLeft = -1;
        for (int i = 0; i < 9; i++) {
            ItemStack s = inv.getStack(i);
            if (!okPick(s, cfg)) continue;
            int left = durLeft(s);
            if (left > bestLeft) { bestLeft = left; best = i; }
        }
        if (best >= 0) { inv.selectedSlot = best; return true; }
        // brak kilofa powyzej progu: albo stop, albo najzdrowszy ze slabych
        if (cfg.antiBreak && !cfg.stopNoPickaxe) {
            for (int i = 0; i < 9; i++) {
                ItemStack s = inv.getStack(i);
                if (!isPick(s)) continue;
                int left = durLeft(s);
                if (left > 1 && left > bestLeft) { bestLeft = left; best = i; }
            }
            if (best >= 0) { inv.selectedSlot = best; return true; }
        }
        return false;
    }

    static void look(ClientPlayerEntity p, Vec3d to) {
        Vec3d e = p.getEyePos();
        double dx = to.x - e.x, dy = to.y - e.y, dz = to.z - e.z;
        double hd = Math.sqrt(dx * dx + dz * dz);
        // gdy cel jest prawie pionowo nad/pod nami, nie zmieniaj yaw (inaczej kamera wariuje)
        float ty = hd > 0.25 ? (float) (MathHelper.atan2(dz, dx) * 180 / Math.PI) - 90f : p.getYaw();
        float tp = MathHelper.clamp((float) -(MathHelper.atan2(dy, hd) * 180 / Math.PI), -89f, 89f);
        ObsiConfig cfg = ObsiConfig.I;
        if (!cfg.smoothAim) { p.setYaw(ty); p.setPitch(tp); return; }
        float max = cfg.aimSpeed;
        float dyaw = MathHelper.wrapDegrees(ty - p.getYaw());
        float dpit = tp - p.getPitch();
        p.setYaw(p.getYaw() + MathHelper.clamp(dyaw, -max, max));
        p.setPitch(p.getPitch() + MathHelper.clamp(dpit, -max, max));
    }

    static boolean bad(MinecraftClient c, BlockPos pos) {
        var s = c.world.getBlockState(pos);
        return s.isOf(Blocks.LAVA) || s.isOf(Blocks.FIRE) || s.isOf(Blocks.SOUL_FIRE) || s.isOf(Blocks.MAGMA_BLOCK);
    }

    /** lawa / ogien / magma przed nami albo dziura 3+ bloki */
    static boolean hazardAhead(MinecraftClient c, ClientPlayerEntity p, Vec3d to) {
        double dx = to.x - p.getX(), dz = to.z - p.getZ();
        double len = Math.sqrt(dx * dx + dz * dz);
        if (len < 0.5) return false;
        dx /= len; dz /= len;
        for (int i = 1; i <= 2; i++) {
            BlockPos f = BlockPos.ofFloored(p.getX() + dx * i, p.getY(), p.getZ() + dz * i);
            if (bad(c, f) || bad(c, f.down())) return true;
            if (c.world.getBlockState(f.down()).isAir() && c.world.getBlockState(f.down(2)).isAir()
                && c.world.getBlockState(f.down(3)).isAir()) return true;
        }
        return false;
    }

    static boolean visible(MinecraftClient c, ClientPlayerEntity p, BlockPos b) {
        Vec3d from = p.getEyePos(), to = Vec3d.ofCenter(b);
        BlockHitResult r = c.world.raycast(new RaycastContext(from, to,
            RaycastContext.ShapeType.OUTLINE, RaycastContext.FluidHandling.NONE, p));
        return r.getType() == HitResult.Type.MISS || r.getBlockPos().equals(b);
    }

    static ItemEntity findDrop(MinecraftClient c) {
        ClientPlayerEntity p = c.player;
        ItemEntity best = null; double bd = Double.MAX_VALUE;
        for (ItemEntity e : c.world.getEntitiesByClass(ItemEntity.class,
                p.getBoundingBox().expand(ObsiConfig.I.collectRadius), x -> x.getStack().isOf(Items.OBSIDIAN) && Math.abs(x.getY() - p.getY()) <= 3.0)) {
            double d = p.squaredDistanceTo(e);
            if (d < bd) { bd = d; best = e; }
        }
        return best;
    }

    static void mine(MinecraftClient c) {
        ClientPlayerEntity p = c.player;
        ObsiConfig cfg = ObsiConfig.I;
        if (c.currentScreen != null) { releaseKeys(c); return; }
        if (!equipPickaxe(c)) { stop(c, "Brak sprawnego kilofa na pasku."); return; }

        if (target != null && !c.world.getBlockState(target).isOf(Blocks.OBSIDIAN)) {
            mined++; minedRun++; target = null; stuck = 0; blocked = 0;
            if (cfg.mineLimit > 0 && minedRun >= cfg.mineLimit) {
                stop(c, "Osiągnięto limit bloków (" + cfg.mineLimit + ")."); return;
            }
        }
        if (target == null) target = findTarget(c);

        if (target == null) {
            // zbieranie wypadnietego obsydianu
            ItemEntity drop = cfg.collectDrops ? findDrop(c) : null;
            if (drop == null) collectTicks = 0;
            if (drop != null && collectTicks < 200) {
                collectTicks++;
                idle = 0;
                Vec3d dp = drop.getPos();
                if (cfg.avoidHazards && hazardAhead(c, p, dp)) { collectTicks = 200; releaseKeys(c); return; }
                look(p, dp);
                c.options.forwardKey.setPressed(true);
                c.options.jumpKey.setPressed(p.horizontalCollision);
                return;
            }
            releaseKeys(c);
            if (++idle > cfg.idleSeconds * 20) finishedArea(c);
            return;
        }
        idle = 0; collectTicks = 0;
        Vec3d center = Vec3d.ofCenter(target);
        look(p, center);
        double dist = p.getEyePos().distanceTo(center);
        if (dist > 4.0) {
            // cel pionowo poza zasiegiem (nad/pod nami) - nie ma sensu pchac sie w sciane
            if (Math.hypot(center.x - p.getX(), center.z - p.getZ()) < 1.2) {
                skip.add(target); target = null; stuck = 0; releaseKeys(c); return;
            }
            if (cfg.avoidHazards && hazardAhead(c, p, center)) {
                skip.add(target); target = null; stuck = 0; releaseKeys(c); return;
            }
            c.options.forwardKey.setPressed(true);
            c.options.jumpKey.setPressed(p.horizontalCollision);
        } else {
            releaseKeys(c);
            if (cfg.smartLos && !visible(c, p, target)) {
                if (++blocked > cfg.blockedSeconds * 20) { skip.add(target); target = null; stuck = 0; blocked = 0; }
                return;
            }
            blocked = 0;
            Vec3d e = p.getEyePos();
            Direction face = Direction.getFacing(e.x - center.x, e.y - center.y, e.z - center.z);
            c.interactionManager.updateBlockBreakingProgress(target, face);
            p.swingHand(Hand.MAIN_HAND);
        }
        if (++stuck > 300) { skip.add(target); target = null; stuck = 0; }
    }

    static void finishedArea(MinecraftClient c) {
        if (!ObsiConfig.I.loop) { stop(c, "Obsydian skopany. Pętla wyłączona, zatrzymano."); return; }
        goHome(c);
    }

    // ---------- /home -> klik w menu -> portal ----------
    static void goHome(MinecraftClient c) {
        releaseKeys(c);
        lastDim = c.world.getRegistryKey();
        homePos = c.player.getPos();
        info(c, "Obsydian skopany. Wykonuję /" + ObsiConfig.I.homeCmd);
        c.player.networkHandler.sendChatCommand(ObsiConfig.I.homeCmd);
        state = State.HOME_SENT; timer = 0; target = null; skip.clear(); cycles++;
    }

    static void homeSent(MinecraftClient c) {
        timer++;
        if (c.currentScreen instanceof HandledScreen<?> hs) {
            if (timer < 8) return;
            ScreenHandler h = hs.getScreenHandler();
            for (Slot s : h.slots) {
                if (s.inventory == c.player.getInventory()) continue; // tylko sloty menu
                if (s.getStack().isOf(Items.OBSIDIAN)) {
                    c.interactionManager.clickSlot(h.syncId, s.id, 0, SlotActionType.PICKUP, c.player);
                    state = State.MENU_CLICKED; timer = 0;
                    return;
                }
            }
            if (timer > 60) { c.player.closeHandledScreen(); state = State.PORTAL_WALK; timer = 0; }
        } else {
            // /home bez menu: serwer odlicza (np. "przeteleportowany za 5s"), stoimy w miejscu
            boolean dimChanged = lastDim != null && !c.world.getRegistryKey().equals(lastDim);
            boolean moved = homePos != null && c.player.getPos().distanceTo(homePos) > 6;
            if ((dimChanged || moved) && timer > 10) { state = State.PORTAL_WALK; timer = 0; }
            else if (timer > 400) { state = State.PORTAL_WALK; timer = 0; } // 20 s i nic sie nie stalo
        }
    }

    static BlockPos findPortal(MinecraftClient c) {
        BlockPos o = c.player.getBlockPos(), best = null; double bd = Double.MAX_VALUE;
        for (int x = -12; x <= 12; x++) for (int y = -4; y <= 4; y++) for (int z = -12; z <= 12; z++) {
            BlockPos b = o.add(x, y, z);
            if (!c.world.getBlockState(b).isOf(Blocks.NETHER_PORTAL)) continue;
            double d = o.getSquaredDistance(b);
            if (d < bd) { bd = d; best = b; }
        }
        return best;
    }

    static void portalWalk(MinecraftClient c) {
        if (c.currentScreen != null) c.player.closeHandledScreen();
        ClientPlayerEntity p = c.player;
        if (c.world.getBlockState(p.getBlockPos()).isOf(Blocks.NETHER_PORTAL)) {
            releaseKeys(c); state = State.PORTAL_WAIT; timer = 0; return;
        }
        BlockPos portal = findPortal(c);
        if (portal == null || ++timer > 400) {
            releaseKeys(c);
            info(c, "Nie znalazłem portalu, wracam do kopania.");
            state = State.MINING; idle = -100; return;
        }
        look(p, Vec3d.ofCenter(portal));
        c.options.forwardKey.setPressed(true);
        c.options.jumpKey.setPressed(p.horizontalCollision);
    }

    static void portalWait(MinecraftClient c) {
        releaseKeys(c);
        boolean dimChanged = lastDim != null && !c.world.getRegistryKey().equals(lastDim);
        if (++timer > ObsiConfig.I.portalSeconds * 20 || (dimChanged && timer > 20)) {
            state = State.MINING; idle = -100; target = null; stuck = 0; // czas na zaladowanie chunkow
        }
    }
}
