package be.sebo.besoplayer.util

import be.sebo.besoplayer.viewmodel.Screen

/**
 * Paysage pendant les vidéos du téléphone (Sébastien, 11/12/2026 14:26 : « est-il possible de forcer le mode paysage
 * d'un smartphone lorsqu'une vidéo est jouée malgré que l'option paysage du smartphone soit désactivée ? », puis
 * 14:34 : dès le début de la vidéo, avec les listes discrètes en paysage par-dessus, et un réglage « Paysage pendant
 * les vidéos » dans Options > Lecture, allumé par défaut).
 *
 * - PAYSAGE : paysage dans les deux sens, selon la façon dont on tient le téléphone
 *   (ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE), même rotation automatique coupée. Documentation d'Android
 *   (élément activity, sensorLandscape) : « The sensor is used even if the user has locked sensor-based rotation ».
 * - LIBRE : l'appli suit de nouveau le réglage du téléphone (ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED).
 * - INCHANGEE : on ne touche à rien. Image dans l'image (la petite fenêtre garde sa forme, l'orientation est revue à
 *   la sortie), et réglage pas encore lu au démarrage (pas de bascule pour rien si Sébastien l'a coupé).
 *
 * Paysage seulement pour une VIDÉO sur le téléphone même (ListeSurVideo.videoSurLeTelephone : une chaîne ou un titre
 * lancé, ni radio, ni envoi à un Chromecast ou à la télé, dont l'écran « Lecture sur votre TV » reste en portrait),
 * jamais sur la télécommande, qui se tient en portrait, et jamais sur la télé. L'arrêt de la vidéo (stopPlayback
 * remet la chaîne à null) rend donc l'orientation libre.
 *
 * Tablettes et pliants ouverts (largeur minimale de 600 dp et plus) : Android ignore toute orientation imposée par une
 * appli qui vise Android 16 ou plus, sans échappatoire à partir d'Android 17 (BesoPlayer vise 37). Rien à faire ici.
 * Le basculement ne recrée pas l'écran (configChanges du manifeste : orientation, screenSize…) : la vidéo continue.
 */
object PaysageVideo {

    enum class Orientation { PAYSAGE, LIBRE, INCHANGEE }

    /**
     * @param reglage « Paysage pendant les vidéos » (null tant qu'il n'est pas lu)
     * @param estTele l'appareil est une télé
     * @param video une vidéo joue sur le téléphone même (ListeSurVideo.videoSurLeTelephone)
     * @param ecran l'écran ouvert
     * @param imageDansImage l'appli est en image dans l'image
     */
    fun decider(reglage: Boolean?, estTele: Boolean, video: Boolean, ecran: Screen, imageDansImage: Boolean): Orientation =
        when {
            estTele -> Orientation.LIBRE
            imageDansImage -> Orientation.INCHANGEE
            reglage == null -> Orientation.INCHANGEE
            !reglage -> Orientation.LIBRE
            !video -> Orientation.LIBRE
            ecran == Screen.REMOTE_CONTROL -> Orientation.LIBRE
            else -> Orientation.PAYSAGE
        }
}
