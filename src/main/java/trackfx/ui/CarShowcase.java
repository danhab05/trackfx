package trackfx.ui;

import javafx.animation.AnimationTimer;
import javafx.geometry.Point3D;
import javafx.scene.AmbientLight;
import javafx.scene.DirectionalLight;
import javafx.scene.Group;
import javafx.scene.SceneAntialiasing;
import javafx.scene.SubScene;
import javafx.scene.paint.Color;
import javafx.scene.paint.PhongMaterial;
import javafx.scene.shape.Cylinder;
import javafx.scene.transform.Rotate;
import trackfx.render.CameraRig;
import trackfx.render.CarModel;

/** Vitrine de l'accueil : la monoplace modélisée dans Blender, aux couleurs du joueur, sur un plateau tournant. */
final class CarShowcase {
    final SubScene view;

    CarShowcase(Color livery, double width, double height) {
        CarModel car = new CarModel(livery, false);
        Group turntable = new Group(car.node);
        Rotate yaw = new Rotate(-35, Rotate.Y_AXIS);
        turntable.getTransforms().add(yaw);
        Cylinder disc = new Cylinder(3.4, 0.04, 64);
        disc.setTranslateY(0.03);
        PhongMaterial discMat = new PhongMaterial(Color.web("#1c1c28"));
        discMat.setSpecularColor(Color.gray(0.25));
        disc.setMaterial(discMat);
        Cylinder rim = new Cylinder(3.5, 0.02, 64);
        rim.setTranslateY(0.045);
        rim.setMaterial(new PhongMaterial(Color.web("#e10600")));

        AmbientLight amb = new AmbientLight(Color.gray(0.42));
        DirectionalLight key = new DirectionalLight(Color.gray(0.85));
        key.setDirection(new Point3D(-0.4, 0.8, 0.5));
        DirectionalLight back = new DirectionalLight(Color.color(0.35, 0.38, 0.5));
        back.setDirection(new Point3D(0.6, 0.3, -0.7));
        Group root = new Group(rim, disc, turntable, amb, key, back);

        view = new SubScene(root, width, height, true, SceneAntialiasing.BALANCED);
        view.setFill(Color.TRANSPARENT);
        CameraRig rig = new CameraRig();
        rig.camera.setFieldOfView(22);
        // Repère circuit (x avant, y haut, z droite) : vue de trois quarts, légèrement plongeante.
        rig.lookAt(0, 3.2, 10.5, 0, 0.35, 0);
        view.setCamera(rig.camera);
        view.setMouseTransparent(true);

        new AnimationTimer() {
            private long last;

            @Override
            public void handle(long now) {
                // S'arrête tout seul quand l'accueil n'est plus affiché.
                if (last != 0 && view.getScene() == null) {
                    stop();
                    return;
                }
                if (last != 0) yaw.setAngle(yaw.getAngle() + (now - last) / 1e9 * 16);
                last = now;
            }
        }.start();
    }
}
