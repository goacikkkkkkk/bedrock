package pl.kratki;

import com.mojang.blaze3d.systems.RenderSystem;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import net.fabricmc.fabric.api.client.command.v2.FabricClientCommandSource;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.rendering.v1.WorldRenderContext;
import net.fabricmc.fabric.api.client.rendering.v1.WorldRenderEvents;
import net.minecraft.block.Blocks;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gl.ShaderProgramKeys;
import net.minecraft.client.render.*;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.text.Text;
import net.minecraft.util.math.*;
import net.minecraft.world.World;

import java.util.ArrayList;
import java.util.List;

import static net.fabricmc.fabric.api.client.command.v2.ClientCommandManager.literal;

public class KratkiEsp implements ClientModInitializer {
    private static final int PROMIEN = 6; // w chunkach
    private boolean wlaczony = false;
    private boolean szukaj1x1 = true;
    private boolean szukaj1x2 = true;
    private int licznik = 0;
    private final List<Box> kratki = new ArrayList<>();

    @Override
    public void onInitializeClient() {
        ClientCommandRegistrationCallback.EVENT.register((dispatcher, access) -> dispatcher.register(
            literal("mod")
                .then(literal("on").executes(c -> { wlaczony = true; licznik = 0; return info(c.getSource(), "ESP włączone"); }))
                .then(literal("off").executes(c -> { wlaczony = false; kratki.clear(); return info(c.getSource(), "ESP wyłączone"); }))
                .then(literal("tryb")
                    .then(literal("1x1").executes(c -> tryb(c.getSource(), true, false)))
                    .then(literal("1x2").executes(c -> tryb(c.getSource(), false, true)))
                    .then(literal("oba").executes(c -> tryb(c.getSource(), true, true))))
        ));

        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            if (client.world == null || client.player == null) { kratki.clear(); return; }
            if (wlaczony && licznik-- <= 0) { licznik = 40; skanuj(client); client.player.sendMessage(Text.literal("[Kratki] znalezione: " + kratki.size()), true); }
        });

        WorldRenderEvents.AFTER_TRANSLUCENT.register(this::rysuj);
    }

    private int tryb(FabricClientCommandSource s, boolean a, boolean b) {
        szukaj1x1 = a;
        szukaj1x2 = b;
        licznik = 0;
        return info(s, "Tryb: " + (a && b ? "1x1 i 1x2" : a ? "1x1" : "1x2"));
    }

    private int info(FabricClientCommandSource s, String tekst) {
        s.sendFeedback(Text.literal("[Kratki] " + tekst));
        return 1;
    }

    private void skanuj(MinecraftClient client) {
        kratki.clear();
        World w = client.world;
        if (w.getRegistryKey() != World.OVERWORLD) return;
        ChunkPos srodek = client.player.getChunkPos();
        int dol = w.getBottomY(); // -64
        BlockPos.Mutable p = new BlockPos.Mutable();

        for (int cx = srodek.x - PROMIEN; cx <= srodek.x + PROMIEN; cx++) {
            for (int cz = srodek.z - PROMIEN; cz <= srodek.z + PROMIEN; cz++) {
                if (!w.getChunkManager().isChunkLoaded(cx, cz)) continue;
                for (int x = cx * 16; x < cx * 16 + 16; x++) {
                    for (int z = cz * 16; z < cz * 16 + 16; z++) {
                        for (int y = dol + 1; y <= dol + 3; y++) {
                            sprawdz(w, p.set(x, y, z).toImmutable());
                        }
                    }
                }
            }
        }
    }

    private boolean bedrock(World w, BlockPos p) {
        return w.getBlockState(p).isOf(Blocks.BEDROCK);
    }

    // wolne pole (deepslate, powietrze itp.) z bedrockiem od góry i dołu
    private boolean pole(World w, BlockPos p) {
        return !bedrock(w, p) && bedrock(w, p.up()) && bedrock(w, p.down());
    }

    private List<BlockPos> otwarteBoki(World w, BlockPos p) {
        List<BlockPos> wynik = new ArrayList<>();
        for (Direction d : Direction.Type.HORIZONTAL) {
            if (!bedrock(w, p.offset(d))) wynik.add(p.offset(d));
        }
        return wynik;
    }

    private void sprawdz(World w, BlockPos p) {
        if (!pole(w, p)) return;
        List<BlockPos> boki = otwarteBoki(w, p);
        if (boki.isEmpty()) {
            if (szukaj1x1) kratki.add(new Box(p));
            return;
        }
        if (!szukaj1x2 || boki.size() != 1) return;
        BlockPos q = boki.get(0);
        // każdą parę liczymy tylko raz
        if (q.getX() < p.getX() || q.getZ() < p.getZ()) return;
        if (pole(w, q) && otwarteBoki(w, q).size() == 1) {
            kratki.add(new Box(p).union(new Box(q)));
        }
    }

    private void rysuj(WorldRenderContext ctx) {
        if (!wlaczony || kratki.isEmpty()) return;
        Vec3d kam = ctx.camera().getPos();
        MatrixStack m = ctx.matrixStack();

        RenderSystem.disableDepthTest(); // widoczne przez ściany
        RenderSystem.setShader(ShaderProgramKeys.POSITION_COLOR);
        BufferBuilder buf = Tessellator.getInstance().begin(VertexFormat.DrawMode.DEBUG_LINES, VertexFormats.POSITION_COLOR);

        m.push();
        m.translate(-kam.x, -kam.y, -kam.z);
        for (Box b : kratki) {
            boolean podwojna = b.getLengthX() > 1.5 || b.getLengthZ() > 1.5;
            // 1x2 = zielony, 1x1 = czerwony
            VertexRendering.drawBox(m, buf, b, podwojna ? 0f : 1f, podwojna ? 1f : 0f, 0f, 1f);
        }
        m.pop();

        BuiltBuffer gotowe = buf.endNullable();
        if (gotowe != null) BufferRenderer.drawWithGlobalProgram(gotowe);
        RenderSystem.enableDepthTest();
    }
}
