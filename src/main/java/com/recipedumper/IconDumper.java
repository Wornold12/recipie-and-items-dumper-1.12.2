package com.recipedumper;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Gui;
import net.minecraft.client.renderer.texture.TextureMap;
import net.minecraftforge.fluids.Fluid;
import net.minecraftforge.fluids.FluidRegistry;
import net.minecraftforge.fluids.FluidStack;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.client.renderer.OpenGlHelper;
import net.minecraft.client.renderer.RenderHelper;
import net.minecraft.client.shader.Framebuffer;
import net.minecraft.command.ICommandSender;
import net.minecraft.item.ItemStack;
import net.minecraft.util.text.TextComponentString;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.fml.common.Loader;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;
import net.minecraftforge.fml.common.gameevent.TickEvent;
import org.lwjgl.BufferUtils;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL12;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.File;
import java.nio.IntBuffer;
import java.util.*;

/** Рендерит иконки порциями каждый кадр, чтобы игра не висела. */
public class IconDumper {
    private static final int SIZE = 64;
    private static IconDumper active;

    private final Map<String, Object> unique = new LinkedHashMap<>();
    private final IntBuffer pixels = BufferUtils.createIntBuffer(SIZE * SIZE);
    private final int[] row = new int[SIZE * SIZE];
    private Iterator<Object> queue;
    private ICommandSender sender;
    private Framebuffer buffer;
    private File dir;
    private int done, failed;

    static void start(ICommandSender sender) {
        if (active != null) {
            say(sender, "Иконки уже рендерятся");
        } else if (DumpPlugin.ingredients == null) {
            say(sender, "JEI еще не загрузился");
        } else if (!OpenGlHelper.isFramebufferEnabled()) {
            say(sender, "Включи FBO в настройках графики (OptiFine: выключи Fast Render)");
        } else {
            IconDumper d = new IconDumper();
            d.sender = sender;
            d.dir = new File(Loader.instance().getConfigDir().getParentFile(), "dumper/textures");
            for (ItemStack s : new Dumper().collect().values()) d.unique.putIfAbsent(Dumper.icon(s), s);
            for (Fluid f : FluidRegistry.getRegisteredFluids().values())
                d.unique.put("_fluids/" + Dumper.safe(f.getName()) + ".png", new FluidStack(f, 1000));
            d.queue = d.unique.entrySet().stream().map(e -> (Object) e).iterator();
            d.buffer = new Framebuffer(SIZE, SIZE, true);
            active = d;
            MinecraftForge.EVENT_BUS.register(d);
            say(sender, "Рендерю иконки: " + d.unique.size());
        }
    }

    private static void say(ICommandSender s, String text) {
        s.sendMessage(new TextComponentString(text));
    }

    @SubscribeEvent
    public void onRender(TickEvent.RenderTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        for (int i = 0; i < 40 && queue.hasNext(); i++) {
            Map.Entry<?, ?> s = (Map.Entry<?, ?>) queue.next();
            try {
                render((String) s.getKey(), s.getValue());
            } catch (Throwable t) {
                failed++;
                System.out.println("[recipedumper] icon " + s.getKey() + ": " + t);
            }
            if (++done % 1000 == 0) say(sender, "Иконки: " + done + "/" + unique.size());
        }
        if (!queue.hasNext()) {
            MinecraftForge.EVENT_BUS.unregister(this);
            buffer.deleteFramebuffer();
            active = null;
            say(sender, "Иконки готовы: " + (done - failed) + ", ошибок " + failed + ". Папка dumper/textures");
        }
    }

    private void render(String name, Object thing) throws Exception {
        Minecraft mc = Minecraft.getMinecraft();
        buffer.bindFramebuffer(true);
        GlStateManager.clearColor(0, 0, 0, 0);
        GlStateManager.clearDepth(1);
        GlStateManager.clear(GL11.GL_COLOR_BUFFER_BIT | GL11.GL_DEPTH_BUFFER_BIT);
        GlStateManager.matrixMode(GL11.GL_PROJECTION);
        GlStateManager.pushMatrix();
        GlStateManager.loadIdentity();
        GlStateManager.ortho(0, 16, 16, 0, 1000, 3000);
        GlStateManager.matrixMode(GL11.GL_MODELVIEW);
        GlStateManager.pushMatrix();
        GlStateManager.loadIdentity();
        GlStateManager.translate(0, 0, -2000);
        try {
            RenderHelper.enableGUIStandardItemLighting();
            GlStateManager.enableRescaleNormal();
            GlStateManager.enableDepth();
            if (thing instanceof ItemStack) {
                mc.getRenderItem().renderItemAndEffectIntoGUI((ItemStack) thing, 0, 0);
            } else {
                FluidStack f = (FluidStack) thing;
                int c = f.getFluid().getColor(f);
                mc.getTextureManager().bindTexture(TextureMap.LOCATION_BLOCKS_TEXTURE);
                GlStateManager.disableLighting();
                GlStateManager.color((c >> 16 & 255) / 255F, (c >> 8 & 255) / 255F, (c & 255) / 255F, 1F);
                new Gui().drawTexturedModalRect(0, 0,
                        mc.getTextureMapBlocks().getAtlasSprite(f.getFluid().getStill(f).toString()), 16, 16);
                GlStateManager.color(1F, 1F, 1F, 1F);
            }
            pixels.clear();
            GL11.glReadPixels(0, 0, SIZE, SIZE, GL12.GL_BGRA, GL12.GL_UNSIGNED_INT_8_8_8_8_REV, pixels);
        } finally {
            RenderHelper.disableStandardItemLighting();
            GlStateManager.matrixMode(GL11.GL_PROJECTION);
            GlStateManager.popMatrix();
            GlStateManager.matrixMode(GL11.GL_MODELVIEW);
            GlStateManager.popMatrix();
            mc.getFramebuffer().bindFramebuffer(true);
        }
        pixels.get(row);
        BufferedImage image = new BufferedImage(SIZE, SIZE, BufferedImage.TYPE_INT_ARGB);
        for (int y = 0; y < SIZE; y++) image.setRGB(0, y, SIZE, 1, row, (SIZE - 1 - y) * SIZE, SIZE);

        File out = new File(dir, name);
        out.getParentFile().mkdirs();
        ImageIO.write(image, "png", out);
    }
}
