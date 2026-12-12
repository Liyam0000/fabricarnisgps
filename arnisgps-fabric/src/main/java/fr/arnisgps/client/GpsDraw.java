package fr.arnisgps.client;

import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.render.RenderLayer;
import net.minecraft.client.render.VertexConsumer;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.util.math.RotationAxis;
import org.joml.Matrix4f;

import java.util.Arrays;

/**
 * Dessin 2D groupé : tous les quads d'un {@link Batch} partent en UN SEUL appel de rendu
 * (au lieu d'un appel par fill()), ce qui garde la mini-carte légère même avec un habillage détaillé.
 * Règle : un Batch doit être terminé (end) avant d'en commencer un autre ou d'utiliser blit().
 */
public final class GpsDraw {
    public static final int BLUE = 0x3B82F6;

    private GpsDraw() {}

    public static final class Batch implements Shapes.Sink {
        private final DrawContext gg;
        private float[] xy = new float[512];
        private int[] colors = new int[256];
        private int vertices;
        private int color = 0xFFFFFFFF;

        private Batch(DrawContext gg) {
            this.gg = gg;
        }

        public Batch color(int argb) { this.color = argb; return this; }

        @Override
        public void fill(int x0, int y0, int x1, int y1) { rect(x0, y0, x1, y1, color); }

        public void rect(float x0, float y0, float x1, float y1, int argb) {
            if (x1 <= x0 || y1 <= y0) return;
            int a = argb >>> 24 & 255, r = argb >> 16 & 255, g = argb >> 8 & 255, b = argb & 255;
            vertex(x0, y0, r, g, b, a);
            vertex(x0, y1, r, g, b, a);
            vertex(x1, y1, r, g, b, a);
            vertex(x1, y0, r, g, b, a);
        }

        private void vertex(float x, float y, int r, int g, int b, int a) {
            if (vertices == colors.length) {
                colors = Arrays.copyOf(colors, vertices * 2);
                xy = Arrays.copyOf(xy, vertices * 4);
            }
            xy[vertices * 2] = x;
            xy[vertices * 2 + 1] = y;
            colors[vertices++] = (a << 24) | (r << 16) | (g << 8) | b;
        }

        /** Segment épais (demi-largeur hw). L'ordre des sommets suit celui de fill() de Minecraft. */
        public void line(float x0, float y0, float x1, float y1, float hw, int argb) {
            float dx = x1 - x0, dy = y1 - y0;
            float len = (float) Math.sqrt(dx * dx + dy * dy);
            if (len < 1e-3f) return;
            float nx = -dy / len * hw, ny = dx / len * hw;
            int a = argb >>> 24 & 255, r = argb >> 16 & 255, g = argb >> 8 & 255, b = argb & 255;
            vertex(x1 + nx, y1 + ny, r, g, b, a);
            vertex(x1 - nx, y1 - ny, r, g, b, a);
            vertex(x0 - nx, y0 - ny, r, g, b, a);
            vertex(x0 + nx, y0 + ny, r, g, b, a);
        }

        /** Disque plein, par lignes horizontales (coordonnées de l'espace courant). */
        public void disc(float cx, float cy, float r, int argb) {
            int rows = (int) Math.ceil(r);
            for (int i = -rows; i < rows; i++) {
                double c = i + 0.5;
                double d = (double) r * r - c * c;
                if (d <= 0) continue;
                float hw = (float) Math.sqrt(d);
                rect(cx - hw, cy + i, cx + hw, cy + i + 1, argb);
            }
        }

        /** Triangle isocèle pointe en haut : sommet en (cx, topY), base de largeur 2*halfBase à topY+h. */
        public void triangleUp(float cx, float topY, float h, float halfBase, int argb) {
            int rows = (int) Math.ceil(h);
            for (int i = 0; i < rows; i++) {
                float hw = (i + 0.5f) / h * halfBase;
                rect(cx - hw, topY + i, cx + hw, topY + i + 1, argb);
            }
        }

        /** Envoie tous les quads en un seul appel, avec la pose courante. */
        public void end() {
            if (vertices == 0) return;
            Matrix4f m = gg.getMatrices().peek().getPositionMatrix();
            gg.draw(consumers -> {
                VertexConsumer vc = consumers.getBuffer(RenderLayer.getGui());
                for (int i = 0; i < vertices; i++) {
                    int c = colors[i];
                    vc.vertex(m, xy[i * 2], xy[i * 2 + 1], 0f).color(c >> 16 & 255, c >> 8 & 255, c & 255, c >>> 24);
                }
            });
        }
    }

    /** Commence un lot de quads dans l'espace de la pose courante. */
    public static Batch begin(DrawContext gg) {
        return new Batch(gg);
    }

    /** Pose en pixels PHYSIQUES (1 unité = 1 pixel écran) centrée sur le point GUI (gx, gy). */
    private static MatrixStack pushPhys(DrawContext gg, double gx, double gy) {
        double g = MapView.guiScale();
        MatrixStack ps = gg.getMatrices();
        ps.push();
        ps.translate((float) gx, (float) gy, 0f);
        ps.scale((float) (1.0 / g), (float) (1.0 / g), 1f);
        return ps;
    }

    // ------------------------------------------------------------------ éléments de GPS

    /** Pastille arrondie (fond de texte). */
    public static void pill(DrawContext gg, int x, int y, int w, int h, int argb) {
        Batch b = begin(gg);
        b.color(argb);
        Shapes.roundRect(b, x, y, w, h, h / 2);
        b.end();
    }

    /** Position du joueur façon GPS : point bleu cerclé de blanc, halo pulsant, cône de direction. */
    public static void playerMarker(DrawContext gg, double sx, double sy, float yaw, float mapRotation) {
        float k = (float) MapView.guiScale();
        MatrixStack ps = pushPhys(gg, sx, sy);
        ps.multiply(RotationAxis.POSITIVE_Z.rotationDegrees(180f + yaw + mapRotation)); // haut = nord si la carte ne tourne pas
        Batch b = begin(gg);

        float ph = (System.currentTimeMillis() % 2200L) / 2200f;
        int haloA = (int) (0x40 * (1f - ph));
        b.disc(0, 0, (7f + 12f * ph) * k, (haloA << 24) | BLUE);

        int len = (int) (26 * k);
        int from = (int) (3 * k);
        for (int i = from; i < len; i++) {
            float f = 1f - (float) i / len;
            int a = (int) (0x90 * f * f);
            float hw = i * 0.62f;
            b.rect(-hw, -i - 1, hw, -i, (a << 24) | BLUE);
        }

        b.disc(0, 0, 7.6f * k, 0x38000000);
        b.disc(0, 0, 6.4f * k, 0xFFFFFFFF);
        b.disc(0, 0, 4.6f * k, 0xFF000000 | BLUE);
        b.end();
        ps.pop();
    }

    /** Épingle de destination : la pointe est en (sx, sy). */
    public static void pin(DrawContext gg, double sx, double sy, int rgb) {
        float k = (float) MapView.guiScale();
        MatrixStack ps = pushPhys(gg, sx, sy);
        Batch b = begin(gg);
        int col = 0xFF000000 | rgb;
        b.disc(0, 0, 3.4f * k, 0x44000000);                       // ombre au sol
        b.triangleUp(0, -9f * k, 9f * k, 5.4f * k, 0xFFFFFFFF);  // pointe (bord blanc)
        b.disc(0, -11f * k, 6.6f * k, 0xFFFFFFFF);                // tête (bord blanc)
        b.triangleUp(0, -7.6f * k, 7.4f * k, 3.9f * k, col);
        b.disc(0, -11f * k, 5f * k, col);
        b.disc(0, -11f * k, 2f * k, 0xFFFFFFFF);
        b.end();
        ps.pop();
    }

    /** Chevron sur le bord de la carte, orienté vers une destination hors champ. */
    public static void edgeArrow(DrawContext gg, double sx, double sy, float angleDeg, int rgb) {
        float k = (float) MapView.guiScale();
        MatrixStack ps = pushPhys(gg, sx, sy);
        ps.multiply(RotationAxis.POSITIVE_Z.rotationDegrees(angleDeg));
        Batch b = begin(gg);
        float h = 10f * k, hb = 7f * k;
        b.triangleUp(0, -h * 0.6f, h, hb, 0xFFFFFFFF);
        b.triangleUp(0, -h * 0.6f + 2.4f * k, h - 3.4f * k, hb - 2.6f * k, 0xFF000000 | rgb);
        b.end();
        ps.pop();
    }

    /** Pointillés du centre vers la destination (angle en degrés horaires depuis le haut). */
    public static void dottedLine(DrawContext gg, double sx, double sy, float angleDeg, double lengthGui, int argb) {
        float k = (float) MapView.guiScale();
        MatrixStack ps = pushPhys(gg, sx, sy);
        ps.multiply(RotationAxis.POSITIVE_Z.rotationDegrees(angleDeg));
        Batch b = begin(gg);
        float end = (float) (lengthGui * k);
        float dot = 1.1f * k;
        for (float d = 14f * k; d < end; d += 8f * k) {
            b.rect(-dot, -d - dot, dot, -d + dot, argb);
        }
        b.end();
        ps.pop();
    }

    /** Pastille ronde avec disque (pour le "N" du nord) : le texte est dessiné ensuite par l'appelant. */
    public static void badge(DrawContext gg, double sx, double sy, float radiusGui, int rgb) {
        float k = (float) MapView.guiScale();
        MatrixStack ps = pushPhys(gg, sx, sy);
        Batch b = begin(gg);
        b.disc(0, 0, (radiusGui + 1.4f) * k, 0x55000000);
        b.disc(0, 0, (radiusGui + 0.8f) * k, 0xFFFFFFFF);
        b.disc(0, 0, radiusGui * k, 0xFF000000 | rgb);
        b.end();
        ps.pop();
    }

    /** Flèche de manoeuvre (angle en degrés horaires depuis le haut). */
    public static void turnIcon(DrawContext gg, double sx, double sy, float angleDeg, int rgb) {
        float k = (float) MapView.guiScale();
        MatrixStack ps = pushPhys(gg, sx, sy);
        ps.multiply(RotationAxis.POSITIVE_Z.rotationDegrees(angleDeg));
        Batch b = begin(gg);
        int col = 0xFF000000 | rgb;
        b.rect(-2.2f * k, -1.5f * k, 2.2f * k, 8f * k, col);
        b.triangleUp(0, -9f * k, 8.5f * k, 6.5f * k, col);
        b.end();
        ps.pop();
    }
}
