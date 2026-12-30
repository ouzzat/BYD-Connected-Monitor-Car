# Caméras DVR pour Google TV

Application Android TV qui affiche en direct les caméras d'un DVR/NVR du réseau
local (RTSP), avec mosaïque et plein écran. Projet Gradle indépendant du reste du dépôt.

## Télécommande

| Touche | Mosaïque | Plein écran |
| --- | --- | --- |
| OK | plein écran | format : écran rempli, zoom, proportions d'origine |
| OK maintenu / Menu | réglages | Menu : réglages |
| ◀ ▶ | se déplacer, changer de page au bord | caméra précédente / suivante |
| ▲ ▼ | se déplacer | basculer HD / SD |
| 1 à 9 | ouvrir la caméra | ouvrir la caméra |
| Retour | quitter | revenir à la mosaïque |

## Installation

1. Sur la TV : Paramètres › Système › À propos, appuyer 7 fois sur « Build »,
   puis activer le débogage USB/réseau dans les Options pour les développeurs.
2. Depuis un ordinateur du même réseau, avec
   [platform-tools](https://developer.android.com/tools/releases/platform-tools) :

```bash
adb connect IP_DE_LA_TV:5555
adb install -r app-debug.apk
```

Si la TV n'affiche que « Débogage sans fil », choisir « Associer avec un code » puis
`adb pair IP:PORT_ASSOCIATION` et `adb connect IP:PORT` avec les ports affichés.

## Premier lancement

Saisir l'adresse du DVR et le mot de passe, puis « Tester et enregistrer ». Le modèle
(Hikvision, Dahua, Uniview, TVT, XMEye, générique) et les caméras sont détectés ; en cas
d'échec, les choisir à la main. RTSP doit être activé dans le DVR (port 554 en général).

Le mot de passe est chiffré sur la TV (Android Keystore). **Ne jamais l'écrire dans ce dépôt.**

## Compilation

JDK 17+, Android SDK 35, Gradle 8.10.2+ :

```bash
cd tv-dvr
gradle testDebugUnitTest lintDebug assembleDebug
```

`local.properties` (non versionné) peut préremplir `dvr.host` et `dvr.user`.
