package io.github.sst.remake.util.monet;

import io.github.sst.remake.util.monet.AlbumPalette.Role;
import static io.github.sst.remake.util.monet.AlbumPalette.Role.*;
import java.awt.*;
import java.awt.geom.RoundRectangle2D;
import java.awt.image.BufferedImage;
import javax.imageio.ImageIO;
import java.io.File;

/** Export exact effect inputs and a contact sheet of ungraded Minecraft captures. */
public final class PaletteProof {
    private static final int PAPER = 0xfff6f5f9, INK = 0xff232131, MUTED = 0xff696778;
    private final BufferedImage image;
    private final Graphics2D graphics;

    private PaletteProof(int width, int height) {
        image = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
        graphics = image.createGraphics();
        graphics.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        graphics.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        graphics.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
        graphics.setColor(new Color(PAPER));
        graphics.fillRect(0,0,width,height);
    }
    private void draw(String text, int x, int baseline, int size, int color, boolean bold) {
        graphics.setFont(new Font("Microsoft YaHei", bold ? Font.BOLD : Font.PLAIN, size));
        graphics.setColor(new Color(color));
        graphics.drawString(text,x,baseline);
    }
    private void save(String name) throws Exception {
        graphics.dispose();
        ImageIO.write(image,"png",new File("docs/screenshots/monet-"+name+".png"));
    }
    private void palette(BufferedImage cover) throws Exception {
        AlbumPalette p = AlbumPalette.extract(cover);
        draw("JELLO   /   MONET",44,45,16,MUTED,true);
        draw("当前封面配色",42,104,40,INK,true);
        draw("HCT   /   12 色",1080,96,20,MUTED,false);
        graphics.setClip(new RoundRectangle2D.Double(44,143,330,330,24,24));
        graphics.drawImage(cover,44,143,330,330,null);
        graphics.setClip(null);
        graphics.setColor(new Color(p.seed));
        graphics.fillOval(46,503,22,22);
        draw(String.format("封面主色    #%06X", p.seed & 0xffffff),80,523,19,INK,true);
        draw("Spotify   /   桌面端封面",45,560,16,MUTED,false);
        Role[] roles = {RAIN, DRIZZLE, SNOW, REFLECTION, MIST, SHADOW, RIM, FAR, SKY, HAZE, GLOW, MOTE};
        String[] names = {"雨滴","雨丝尾光","降雪","湿地反射","近雾","雾中暗部","雾缘光","远雾","高空雾色","薄霭 Haze","柔光","漂浮光尘"};
        for (int i=0;i<roles.length;i++) {
            int x = 414 + i%4 * 209, y = 143 + i/4 * 150;
            int rgb = AlbumPalette.boost(p.color(roles[i]), 50);
            graphics.setColor(new Color(rgb));
            graphics.fillRoundRect(x,y,193,82,16,16);
            draw(names[i],x,y+113,18,INK,true);
            draw(String.format("#%06X",rgb & 0xffffff),x+110,y+113,16,MUTED,false);
        }
        save("palette");
    }
    private void comparison() throws Exception {
        draw("JELLO   /   MONET GARDEN",32,44,17,MUTED,true);
        draw("Color Boost    0",32,100,30,INK,true);
        draw("Color Boost    50",738,100,30,INK,true);
        draw("默认",1010,99,20,MUTED,false);
        int x = 32;
        for (String file : new String[]{"original", "album"}) {
            BufferedImage frame = ImageIO.read(new File("build/monet-smoke/screenshots/"+file+".png"));
            graphics.drawImage(frame,x,126,x+690,606,180,40,1100,680,null);
            x += 706;
        }
        save("boost");
    }

    private void sequence() throws Exception {
        draw("JELLO   /   MONET",32,40,16,MUTED,true);
        draw("换色过渡",30,92,34,INK,true);
        draw("同一机位   /   2.4 秒   /   CIELAB",1120,90,18,MUTED,false);
        String[] files={"album","mid","amber"};
        String[] captions={"当前 Spotify 封面","过渡中","暖色测试封面"};
        for (int i=0;i<3;i++) {
            int x=32+472*i;
            BufferedImage scene = ImageIO.read(new File("build/monet-smoke/screenshots/"+files[i]+".png"));
            graphics.drawImage(scene,x,123,x+456,453,198,40,1082,680,null);
            draw(captions[i],x,491,20,INK,true);
        }
        save("transition");
    }
    public static void main(String[] args) throws Exception {
        new File("docs/screenshots").mkdirs();
        new PaletteProof(1280,602).palette(ImageIO.read(new File("build/monet-preview/cover.img")));
        new PaletteProof(1464,526).sequence();
        new PaletteProof(1460,638).comparison();
    }
}
