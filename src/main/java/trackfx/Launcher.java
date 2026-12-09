package trackfx;

import javafx.application.Application;

/**
 * Point d'entrée. Une classe qui n'hérite pas d'Application permet de lancer le jeu depuis un jar « fat »
 * (JavaFX sur le classpath) sans erreur « JavaFX runtime components are missing ».
 */
public final class Launcher {
    private Launcher() {}

    public static void main(String[] args) {
        Application.launch(TrackFxApp.class, args);
    }
}
