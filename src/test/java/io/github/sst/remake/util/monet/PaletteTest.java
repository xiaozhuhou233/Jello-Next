package io.github.sst.remake.util.monet;

import io.github.sst.remake.util.monet.AlbumPalette.Role;
import io.github.sst.remake.util.monet.material.hct.Hct;
import java.awt.image.BufferedImage;
import java.util.*;

public final class PaletteTest {
    private static AlbumPalette sample(int color) {
        var image = new BufferedImage(32,32,BufferedImage.TYPE_INT_ARGB);
        for (int x=0; x<32; x++) for (int y=0; y<32; y++) image.setRGB(x, y, color);
        return AlbumPalette.extract(image);
    }

    public static void main(String[] args) {
        assert sample(0) == null;
        for (int rgb : new int[]{0xffffffff,0xff888888,0xff000000,0xffff0000,0xff00ff00,0xff0000ff,0xffff44ee}) {
            AlbumPalette palette = sample(rgb);
            Set<Integer> distinct = new HashSet<>();
            for (Role role : Role.values()) {
                int color = palette.color(role);
                assert AlbumPalette.boost(color, 0) == color;
                Hct normal = Hct.fromInt(color);
                Hct enhanced = Hct.fromInt(AlbumPalette.boost(color, 50));
                Hct full = Hct.fromInt(AlbumPalette.boost(color, 100));
                assert Math.abs(normal.getTone() - full.getTone()) < 1;
                assert full.getChroma() < 44;
                if (role == Role.SHADOW || role == Role.REFLECTION) {
                    assert enhanced.getChroma() > normal.getChroma() + 4 : role;
                    assert full.getChroma() > enhanced.getChroma() - 1;
                }
                assert distinct.add(color) : role;
                assert Hct.fromInt(color).getChroma() < 28 : role;
            }
            assert Hct.fromInt(palette.color(Role.SHADOW)).getTone() < Hct.fromInt(palette.color(Role.MIST)).getTone();
        }
        var blue = sample(0xff2535fe);
        var amber = sample(0xfff79d1a);
        PaletteFade fade = new PaletteFade();
        fade.change(blue, 0, 100);
        fade.update(50);
        assert fade.amount() == .5f;
        fade.update(100);
        assert fade.amount() == 1;
        fade.change(amber, 100, 100);
        fade.update(150);
        int mid = fade.color(Role.RAIN);
        assert mid != blue.color(Role.RAIN) && mid != amber.color(Role.RAIN);
        fade.change(blue, 150, 100);
        assert fade.color(Role.RAIN) == mid;
        fade.update(250);
        assert fade.color(Role.RAIN) == blue.color(Role.RAIN);
        fade.change(null,250,100);
        fade.update(350);
        assert fade.amount() == 0;
        System.out.println("Monet chroma, roles, transparent/grayscale artwork, fade interruption and reset passed");
    }
}
