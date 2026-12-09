package trackfx.render;

import java.util.HashMap;
import java.util.Map;

import javafx.scene.Group;
import javafx.scene.Node;
import javafx.scene.paint.Color;
import javafx.scene.paint.PhongMaterial;
import javafx.scene.shape.CullFace;
import javafx.scene.shape.MeshView;
import javafx.scene.transform.Affine;
import javafx.scene.transform.Rotate;
import javafx.scene.transform.Translate;
import trackfx.sim.Car;
import trackfx.sim.Track;

/**
 * Monoplace modélisée dans Blender (blender/build_car.py -> resources/trackfx/models/*.obj) : carrosserie et deux
 * modèles de roue (avant, arrière). Les matériaux "livery" et "livery_dark" prennent la couleur choisie par le
 * joueur. Placée chaque image depuis l'état de la simulation ; les roues avant braquent et toutes tournent.
 */
public final class CarModel {
    public static final String BODY = "/trackfx/models/car_body.obj";
    public static final String WHEEL_FRONT = "/trackfx/models/wheel_front.obj";
    public static final String WHEEL_REAR = "/trackfx/models/wheel_rear.obj";
    /** Position des roues dans le repère voiture (x avant, z droite) et rayons : identiques au script Blender. */
    private static final double AXLE_X = 1.7, TRACK_HALF = 0.78, FRONT_R = 0.36, REAR_R = 0.36; // F1 2026 (RB22)

    public final Group node = new Group();
    private final Affine pose = new Affine();
    private final Rotate[] spin = new Rotate[4];
    private final Rotate[] steer = new Rotate[2];
    private double wheelAngle;

    public CarModel(Color livery, boolean ghost) {
        PhongMaterial ghostMat = new PhongMaterial(Color.color(0.35, 0.75, 1.0, 0.38));
        Map<String, PhongMaterial> mats = new HashMap<>();
        add(node, ObjModel.load(BODY), mats, livery, ghost ? ghostMat : null);
        ObjModel front = ObjModel.load(WHEEL_FRONT), rear = ObjModel.load(WHEEL_REAR);
        for (int k = 0; k < 4; k++) {
            boolean isFront = k < 2;
            int side = k % 2 == 0 ? 1 : -1; // 1 = droite (repère voiture)
            double radius = isFront ? FRONT_R : REAR_R;
            Group wheel = new Group();
            add(wheel, isFront ? front : rear, mats, livery, ghost ? ghostMat : null);
            // La roue tourne autour de son axe (z local JavaFX = axe des roues).
            spin[k] = new Rotate(0, Rotate.Z_AXIS);
            wheel.getTransforms().add(spin[k]);
            Group holder = new Group(wheel);
            // Repère voiture (x avant, y haut, z droite) -> local JavaFX (x, -y, -z).
            double x = isFront ? AXLE_X : -AXLE_X, z = side * TRACK_HALF * (isFront ? 1 : 1.03);
            holder.getTransforms().add(new Translate(x, -radius, -z));
            if (isFront) {
                steer[k] = new Rotate(0, Rotate.Y_AXIS);
                holder.getTransforms().add(steer[k]);
            }
            node.getChildren().add(holder);
        }
        node.getTransforms().add(pose);
        node.setMouseTransparent(true);
    }

    private static void add(Group g, ObjModel model, Map<String, PhongMaterial> mats, Color livery, PhongMaterial override) {
        // Les logos (matériaux "decal_*", fond transparent) après la carrosserie : posés 6 mm au-dessus, ils doivent
        // être dessinés une fois la peinture en place. Le fantôme n'en a pas.
        for (boolean decals : new boolean[]{false, true}) {
            for (ObjModel.Part p : model.parts) {
                if (p.material().startsWith("decal_") != decals || (decals && override != null)) continue;
                MeshView v = new MeshView(p.mesh());
                v.setCullFace(CullFace.NONE);
                v.setMaterial(override != null ? override : mats.computeIfAbsent(p.material(), n -> material(p, livery)));
                g.getChildren().add(v);
            }
        }
    }

    /** Logo de la livrée (textures/logos/<nom>.png), éclairé comme la peinture. */
    private static PhongMaterial decal(String logo) {
        PhongMaterial m = new PhongMaterial(Color.WHITE);
        m.setDiffuseMap(new javafx.scene.image.Image(CarModel.class.getResource("/trackfx/textures/logos/" + logo + ".png").toExternalForm(), 1024, 1024, true, true));
        m.setSpecularColor(Color.gray(0.2));
        m.setSpecularPower(16);
        return m;
    }

    private static PhongMaterial material(ObjModel.Part p, Color livery) {
        if (p.material().startsWith("decal_")) return decal(p.material().substring(6));
        Color c = switch (p.material()) {
            case "livery" -> livery;
            case "livery_dark" -> livery.deriveColor(0, 1, 0.68, 1);
            default -> p.color();
        };
        PhongMaterial m = new PhongMaterial(c);
        // Brillance Blender (Ns, 0..1000) -> reflet Phong.
        double shine = p.shininess();
        m.setSpecularColor(Color.gray(Math.min(0.45, 0.08 + shine / 1600)));
        m.setSpecularPower(Math.max(6, Math.min(90, shine / 6)));
        switch (p.material()) {
            // Peinture vernie : reflet blanc net du soleil sur la carrosserie, comme une vraie F1.
            // RB22 : bleu nuit satiné (peu de reflet), rouge et jaune plus brillants.
            case "livery", "livery_dark" -> { m.setSpecularColor(Color.gray(0.2)); m.setSpecularPower(16); }
            case "accent", "rb_yellow" -> { m.setSpecularColor(Color.gray(0.45)); m.setSpecularPower(36); }
            // Carbone verni : reflet plus doux.
            case "carbon" -> { m.setSpecularColor(Color.gray(0.32)); m.setSpecularPower(28); }
            case "visor", "helmet" -> { m.setSpecularColor(Color.gray(0.7)); m.setSpecularPower(80); }
            default -> { }
        }
        return m;
    }

    /** Place la voiture (position, cap, tangage le long de la route), braque et fait tourner les roues. */
    public void update(Car car, Track track, double dtSeconds) {
        double hx = car.hx, hz = car.hz;
        // Tangage : pente de la route dans l'axe de la voiture.
        int i = car.pos.seg;
        double slope = car.escape >= 0 ? 0 : track.slope(i) * (hx * track.tx[i] + hz * track.tz[i]);
        double fx = hx, fy = slope, fz = hz, fl = Math.sqrt(fx * fx + fy * fy + fz * fz);
        fx /= fl; fy /= fl; fz /= fl;
        double rxv = -hz, rzv = hx; // droite, horizontale
        // Haut = droite x avant.
        double ux = 0 * fz - rzv * fy, uy = rzv * fx - rxv * fz, uz = rxv * fy - 0 * fx;
        double ul = Math.sqrt(ux * ux + uy * uy + uz * uz);
        ux /= ul; uy /= ul; uz /= ul;
        // Droite recalculée = avant x haut.
        double Rx = fy * uz - fz * uy, Ry = fz * ux - fx * uz, Rz = fx * uy - fy * ux;
        // Matrice repère circuit (colonnes avant, haut, droite) conjuguée par J = diag(1, -1, -1).
        pose.setToTransform(
                fx, -ux, -Rx, car.x,
                -fy, uy, Ry, -(car.y + 0.02),
                -fz, uz, Rz, -car.z);
        double steerDeg = Math.toDegrees(car.steer * Car.MAX_STEER / (1 + Math.abs(car.forwardSpeed) / Car.STEER_SPEED_FALLOFF));
        // Braquage autour de l'axe vertical local (Y JavaFX, vers le bas) : angle positif = roues vers la droite.
        steer[0].setAngle(steerDeg);
        steer[1].setAngle(steerDeg);
        // Rotation autour de l'axe des roues (z local, vers la gauche) : angle positif = le haut du pneu avance.
        wheelAngle += Math.toDegrees(car.forwardSpeed * dtSeconds / 0.365);
        wheelAngle %= 360;
        for (int k = 0; k < 4; k++) spin[k].setAngle(wheelAngle);
    }

    public void setVisible(boolean v) { node.setVisible(v); }

    public Node node() { return node; }
}
