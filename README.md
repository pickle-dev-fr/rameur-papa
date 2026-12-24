# Rameur

Appli Android pour le rameur Skandika Venn. Muse prépare la séance dans un Google Sheet, l'appli la guide
(phases, cadence, bips), puis enregistre le résultat dans le Sheet et dans Santé Connect.

- `app/` : l'appli. L'écran est `app/src/main/assets/page.html` ; Kotlin s'occupe du Bluetooth, du réseau et de Santé Connect.
- `google-sheet/Code.gs` : le script à coller dans le Google Sheet. Le mode d'emploi est en haut du fichier.
- `.github/workflows/apk.yml` : compile l'APK à chaque envoi et le publie dans Releases.

Le protocole Bluetooth de la console est décrit dans `Protocole.kt` et vérifié sur des trames réelles dans `ProtocoleTest.kt`.

## Versions

- `main` : chaque envoi publie une version, que l'appli propose d'installer à l'ouverture.
- `appli` : chaque envoi publie une préversion, que l'appli ignore.

Android n'installe une mise à jour que si la signature est la même. Elle vient des secrets `SIGNATURE_BASE64` et
`SIGNATURE_MOT_DE_PASSE` du dépôt. Garde une copie de la clé : sans elle, il faut désinstaller l'appli pour la mettre à jour.
