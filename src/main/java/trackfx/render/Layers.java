package trackfx.render;

import java.util.LinkedHashMap;
import java.util.Map;

/** Les maillages d'un monde en construction, regroupés par matériau. */
public final class Layers {
    public final Palette palette = new Palette();
    /** Couleurs de palette, opaque. */
    public final MeshBuilder pal = new MeshBuilder(palette);
    /** Chaussée (texture d'asphalte). */
    public final MeshBuilder asphalt = new MeshBuilder(palette);
    /** Bannières, une par style. */
    public final MeshBuilder[] banners = new MeshBuilder[Textures.BANNER_STYLES.length];
    /** Public des tribunes. */
    public final MeshBuilder crowd = new MeshBuilder(palette);
    /** Grillages (transparents : dessinés en dernier). */
    public final MeshBuilder fence = new MeshBuilder(palette);
    /** Lumières (auto-éclairées). */
    public final MeshBuilder glow = new MeshBuilder(palette);
    /** Mer, piscines. */
    public final MeshBuilder water = new MeshBuilder(palette);
    /** Trajectoire idéale (affichable / masquable). */
    public final MeshBuilder line = new MeshBuilder(palette);
    /** Façades par teinte ("#rrggbb" + "m" pour moderne). */
    public final Map<String, MeshBuilder> facades = new LinkedHashMap<>();

    public Layers() {
        for (int k = 0; k < banners.length; k++) banners[k] = new MeshBuilder(palette);
    }

    public MeshBuilder facade(String tint, boolean modern) {
        return facades.computeIfAbsent(tint + (modern ? "m" : ""), k -> new MeshBuilder(palette));
    }

    /** Façade de la Riviera aux couleurs cuites ("r" immeuble ancien, "t" tour) : voir {@link Textures#riviera}. */
    public MeshBuilder riviera(String wall, boolean tower) {
        return riviera(wall, tower ? 't' : 'r');
    }

    /** Façade de la Riviera d'une variante donnée (voir {@link Textures#riviera(String, char)}). */
    public MeshBuilder riviera(String wall, char kind) {
        return facades.computeIfAbsent(wall + kind, k -> new MeshBuilder(palette));
    }

    /**
     * Façade de la Riviera avec brume (tranche 0..{@link Haze#BANDS}-1), partie à l'ombre d'un autre bâtiment ou au
     * soleil, et nuance de luminosité 0..2 propre à l'immeuble.
     */
    public MeshBuilder riviera(String wall, char kind, int band, boolean shadowed, int shade) {
        return facades.computeIfAbsent(wall + kind + band + (shadowed ? 'd' : 'l') + shade, k -> new MeshBuilder(palette));
    }

    /** Sol texturé par nature (voir {@link Textures#ground(char)}), tranche de brume et nuance 0..2. */
    public final Map<String, MeshBuilder> grounds = new LinkedHashMap<>();

    public MeshBuilder ground(char kind, int band, int shade) {
        return grounds.computeIfAbsent("" + kind + band + shade, k -> new MeshBuilder(palette));
    }

    /** Toits de tuiles photographiées, par tranche de brume et nuance 0..2. */
    public final Map<String, MeshBuilder> roofs = new LinkedHashMap<>();

    public MeshBuilder roof(int band, int shade) {
        return roofs.computeIfAbsent("" + band + shade, k -> new MeshBuilder(palette));
    }

    /** Palette avec brume : tranche 0 = {@link #pal}. */
    private final MeshBuilder[] palHaze = new MeshBuilder[Haze.BANDS];

    public MeshBuilder pal(int band) {
        if (band <= 0) return pal;
        band = Math.min(band, Haze.BANDS - 1);
        if (palHaze[band] == null) palHaze[band] = new MeshBuilder(palette);
        return palHaze[band];
    }

    /** Palette brumeuse de la tranche donnée (null si inutilisée). */
    public MeshBuilder palHaze(int band) { return palHaze[band]; }

    /** Gomme déposée sur la trajectoire (translucide). */
    public final MeshBuilder rubber = new MeshBuilder(palette);
    /** Grandes zones d'enrobé plus sombre (reprises de chaussée), très douces : la route n'est jamais uniforme. */
    public final MeshBuilder tones = new MeshBuilder(palette);
    /** Marques sur la chaussée : taches, rapiéçages, fissures, traces de freinage (atlas Textures.stains). */
    public final MeshBuilder stains = new MeshBuilder(palette);
    /** Poussière le long des rails (translucide). */
    public final MeshBuilder dust = new MeshBuilder(palette);
    /** Lignes blanches peintes, usées (translucides). */
    public final MeshBuilder paint = new MeshBuilder(palette);

    /** Garde-corps des balcons (transparents : dessinés avec les grillages). */
    public final MeshBuilder railing = new MeshBuilder(palette);
}
