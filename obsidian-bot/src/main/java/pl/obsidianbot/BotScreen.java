package pl.obsidianbot;

import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.block.ChestBlock;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.client.gui.widget.TextFieldWidget;
import net.minecraft.text.Text;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.hit.HitResult;

public class BotScreen extends Screen {

    private final BotController bot = BotController.get();
    private String info = "";

    public BotScreen() {
        super(Text.literal("Obsidian Bot"));
    }

    @Override
    protected void init() {
        int cx = this.width / 2;
        int y = this.height / 2 - 80;

        addDrawableChild(ButtonWidget.builder(Text.literal("START"), b -> {
            bot.start();
            close();
        }).dimensions(cx - 100, y, 98, 20).build());

        addDrawableChild(ButtonWidget.builder(Text.literal("STOP"), b -> bot.stop("zatrzymano przyciskiem"))
                .dimensions(cx + 2, y, 98, 20).build());

        addDrawableChild(ButtonWidget.builder(Text.literal("Ustaw skrzynke (patrz na nia)"), b -> setChest())
                .dimensions(cx - 100, y + 26, 200, 20).build());

        addDrawableChild(ButtonWidget.builder(Text.literal("Skrzynka: automatycznie (najblizsza)"), b -> {
            bot.chestPos = null;
            info = "Skrzynka: auto";
        }).dimensions(cx - 100, y + 50, 200, 20).build());

        TextFieldWidget field = new TextFieldWidget(this.textRenderer, cx - 100, y + 86, 200, 20,
                Text.literal("Komenda domu"));
        field.setMaxLength(64);
        field.setText(bot.homeCommand);
        field.setChangedListener(s -> bot.homeCommand = s.trim().isEmpty() ? "home" : s.trim());
        addDrawableChild(field);
    }

    private void setChest() {
        MinecraftClient mc = MinecraftClient.getInstance();
        if (mc.player == null || mc.world == null) {
            return;
        }
        HitResult hr = mc.player.raycast(6.0, 1.0f, false);
        if (hr instanceof BlockHitResult bhr && hr.getType() == HitResult.Type.BLOCK) {
            BlockState s = mc.world.getBlockState(bhr.getBlockPos());
            if (s.getBlock() instanceof ChestBlock || s.isOf(Blocks.BARREL)) {
                bot.chestPos = bhr.getBlockPos().toImmutable();
                info = "Zapisano skrzynke: " + bot.chestPos.toShortString();
                return;
            }
        }
        info = "Nie patrzysz na skrzynke/beczke (zasieg 6 blokow)";
    }

    @Override
    public void render(DrawContext ctx, int mouseX, int mouseY, float delta) {
        super.render(ctx, mouseX, mouseY, delta);
        int cx = this.width / 2;
        int y = this.height / 2 - 80;
        ctx.drawCenteredTextWithShadow(this.textRenderer, this.title, cx, y - 16, 0xFFFFFF);
        ctx.drawTextWithShadow(this.textRenderer, Text.literal("Komenda domu (bez /):"), cx - 100, y + 75, 0xA0A0A0);
        int ty = y + 114;
        ctx.drawCenteredTextWithShadow(this.textRenderer, Text.literal("Stan: " + bot.status), cx, ty, 0xFFFF55);
        ctx.drawCenteredTextWithShadow(this.textRenderer,
                Text.literal("Cykle: " + bot.cycles + "   Odlozono obsydianu: " + bot.deposited), cx, ty + 12, 0xFFFFFF);
        String chest = bot.chestPos == null ? "auto" : bot.chestPos.toShortString();
        ctx.drawCenteredTextWithShadow(this.textRenderer, Text.literal("Skrzynka: " + chest), cx, ty + 24, 0xFFFFFF);
        if (!info.isEmpty()) {
            ctx.drawCenteredTextWithShadow(this.textRenderer, Text.literal(info), cx, ty + 36, 0x55FF55);
        }
    }

    @Override
    public boolean shouldPause() {
        return false;
    }
}
