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
import net.minecraft.entity.player.PlayerInventory;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.registry.RegistryKey;
import net.minecraft.screen.ScreenHandler;
import net.minecraft.screen.slot.Slot;
import net.minecraft.screen.slot.SlotActionType;
import net.minecraft.text.Text;
import net.minecraft.util.Hand;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.World;
import org.lwjgl.glfw.GLFW;

import java.util.HashSet;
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

    // ---------- STEROWANIE ----------
    public static void start(MinecraftClient c) {
        enabled = true; state = State.MINING; idle = 0; stuck = 0; target = null; skip.clear();
        info(c, "§aWłączono.");
    }

    public static void stop(MinecraftClient c, String reason) {
        boolean was = enabled;
        enabled = false;
        if (c != null && c.options != null) releaseKeys(c);
        if (reason != null) warn(c, reason);
        else if (was) info(c, "§cWyłączono.");
    }

    public static void toggle(MinecraftClient c) {
        if (enabled) stop(c, null); else start(c);
    }

    static void releaseKeys(MinecraftClient c) {
        c.options.forwardKey.setPressed(false);
        c.options.jumpKey.setPressed(false);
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
        if (cfg.stopLowHp && c.player.getHealth() <= cfg.hpThreshold) {
            stop(c, "Niskie zdrowie (" + (int) c.player.getHealth() + "). Zatrzymano."); return;
        }
        if (cfg.stopFullInv && state == State.MINING && inventoryFull(c.player.getInventory())) {
            stop(c, "Ekwipunek pełny. Zatrzymano."); return;
        }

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

    static boolean equipPickaxe(MinecraftClient c) {
        PlayerInventory inv = c.player.getInventory();
        for (int i = 0; i < 9; i++) {
            ItemStack s = inv.getStack(i);
            if (s.isOf(Items.NETHERITE_PICKAXE) || s.isOf(Items.DIAMOND_PICKAXE)) {
                inv.selectedSlot = i; return true;
            }
        }
        return false;
    }

    static void look(ClientPlayerEntity p, Vec3d to) {
        Vec3d e = p.getEyePos();
        double dx = to.x - e.x, dy = to.y - e.y, dz = to.z - e.z;
        p.setYaw((float) (MathHelper.atan2(dz, dx) * 180 / Math.PI) - 90f);
        p.setPitch((float) -(MathHelper.atan2(dy, Math.sqrt(dx * dx + dz * dz)) * 180 / Math.PI));
    }

    static void mine(MinecraftClient c) {
        ClientPlayerEntity p = c.player;
        if (c.currentScreen != null) return;
        if (!equipPickaxe(c)) { stop(c, "Brak diamentowego/netherytowego kilofa na pasku."); return; }

        if (target != null && !c.world.getBlockState(target).isOf(Blocks.OBSIDIAN)) {
            mined++; target = null; stuck = 0;
        }
        if (target == null) target = findTarget(c);

        if (target == null) {
            releaseKeys(c);
            if (++idle > ObsiConfig.I.idleSeconds * 20) finishedArea(c);
            return;
        }
        idle = 0;
        Vec3d center = Vec3d.ofCenter(target);
        look(p, center);
        double dist = p.getEyePos().distanceTo(center);
        if (dist > 4.0) {
            c.options.forwardKey.setPressed(true);
            c.options.jumpKey.setPressed(p.horizontalCollision);
        } else {
            releaseKeys(c);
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
