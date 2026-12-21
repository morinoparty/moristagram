/*
 * Written in 2026 by Nikomaru <nikomaru@nikomaru.dev>
 *
 * To the extent possible under law, the author(s) have dedicated all copyright and related and neighboring rights to this software to the public domain worldwide.This software is distributed without any warranty.
 *
 * You should have received a copy of the CC0 Public Domain Dedication along with this software.
 * If not, see <http://creativecommons.org/publicdomain/zero/1.0/>.
 */

package party.morino.moristagram.client;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.textures.FilterMode;
import java.util.List;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElement;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.util.FormattedCharSequence;
import party.morino.moristagram.qr.QrMatrix;
import party.morino.moristagram.qr.QrPanel;
import party.morino.moristagram.qr.QrPanelLayout;

/**
 * HUD の右端に、投稿画面の QR コードを描く (設計の 4.8)。
 *
 * <p>画面を開いていないときは、HudElementRegistry.addLast で登録した HUD として描く。Fabric API はこれを字幕と一緒に、
 * ほかの HUD より後に描くので、スコアボードなどに覆われない。
 *
 * <p>チャットを開いているときは、HUD の字幕はチャットの画面より先に描かれ、チャットに覆われる。
 * そのため HUD では描かず、チャットの画面の部品の後、ツールチップの前に描く ({@link #afterChat})。
 */
final class QrHud implements HudElement {
    static final Identifier ID = Identifier.fromNamespaceAndPath("moristagram", "qr_code");

    private static final int BACKGROUND = 0xE0101418;
    private static final int ACCENT = 0xFF55FF55;
    private static final int TEXT = 0xFFFFFFFF;
    private static final int LIGHT = 0xFFFFFFFF;
    private static final int DARK = 0xFF000000;
    private static final Component SCAN = Component.translatable("moristagram.qr.scan");

    private final Minecraft client;
    private final QrPanel<Thumbnail> panel;

    QrHud(Minecraft client, QrPanel<Thumbnail> panel) {
        this.client = client;
        this.panel = panel;
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor graphics, DeltaTracker deltaTracker) {
        // ほかの画面では、画面の背景や部品と重なって読み取れないので描かない。チャットは afterChat で描く
        if (client.gui.screen() == null) {
            draw(graphics);
        }
    }

    /** ScreenEvents.afterForeground に、チャットの画面ごとに登録する。 */
    void afterChat(Screen screen, GuiGraphicsExtractor graphics, int mouseX, int mouseY, float tickDelta) {
        draw(graphics);
    }

    private void draw(GuiGraphicsExtractor graphics) {
        QrPanel.Shown<Thumbnail> shown = panel.shown();
        // F1 で HUD を隠しているときは描かない
        if (shown == null || client.gui.hud.isHidden()) {
            return;
        }
        Font font = client.font;
        Thumbnail thumbnail = shown.thumbnail();
        QrMatrix matrix = shown.matrix();
        int guiScale = client.getWindow().getGuiScale();
        QrPanelLayout layout = QrPanelLayout.compute(
            graphics.guiWidth(), graphics.guiHeight(), guiScale, matrix.sizeWithQuietZone(),
            thumbnail == null ? 0 : (double) thumbnail.height() / thumbnail.width(),
            width -> font.split(SCAN, width).size(), font.lineHeight);

        int left = layout.x();
        int right = layout.x() + layout.width();
        graphics.fill(left, layout.y(), right, layout.y() + layout.height(), BACKGROUND);
        graphics.fill(left, layout.y(), right, layout.y() + 1, ACCENT);

        int contentLeft = layout.contentX();
        int contentRight = contentLeft + layout.contentWidth();
        if (thumbnail != null && layout.thumbnailHeight() > 0) {
            // 見本は縮めて描くので、ぼやけても粗くならない線形補間にする。QR コードはテクスチャを使わないので影響しない
            graphics.blit(
                thumbnail.texture().getTextureView(), RenderSystem.getSamplerCache().getClampToEdge(FilterMode.LINEAR),
                contentLeft, layout.thumbnailY(), contentRight, layout.thumbnailY() + layout.thumbnailHeight(), 0, 1, 0, 1);
        }

        List<FormattedCharSequence> lines = font.split(SCAN, layout.contentWidth());
        for (int i = 0; i < lines.size(); i++) {
            FormattedCharSequence line = lines.get(i);
            graphics.text(font, line, contentLeft + (layout.contentWidth() - font.width(line)) / 2, layout.textY() + i * font.lineHeight, TEXT, false);
        }

        drawQr(graphics, matrix, layout, guiScale);

        int barRight = contentLeft + Math.round(layout.contentWidth() * panel.remaining());
        graphics.fill(contentLeft, layout.barY(), barRight, layout.barY() + QrPanelLayout.BAR_HEIGHT, ACCENT);
    }

    /** 画面のピクセルの単位で描き、1 モジュールを整数ピクセルにする。周りの白いクワイエットゾーンも描く。 */
    private static void drawQr(GuiGraphicsExtractor graphics, QrMatrix matrix, QrPanelLayout layout, int guiScale) {
        int module = layout.modulePixels();
        int left = layout.qrPixelX();
        int top = layout.qrPixelY();
        int side = matrix.sizeWithQuietZone() * module;
        graphics.pose().pushMatrix();
        graphics.pose().scale(1f / guiScale, 1f / guiScale);
        graphics.fill(left, top, left + side, top + side, LIGHT);
        matrix.forEachDarkRun((x, y, length) ->
            graphics.fill(left + x * module, top + y * module, left + (x + length) * module, top + (y + 1) * module, DARK));
        graphics.pose().popMatrix();
    }
}
