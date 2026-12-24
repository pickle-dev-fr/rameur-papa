# Skandika Venn App

Appli Android pour le rameur **Skandika Venn** (SF-265x). Elle se connecte à la console en Bluetooth, guide une séance
préparée par une IA, puis enregistre le résultat dans un Google Sheet et dans Santé Connect.

<img src="docs/seance.png" alt="Séance guidée : temps restant, cadence à tenir, coups, distance et calories" width="260">

> Projet personnel, sans lien avec Skandika. Testé sur un seul rameur : un Venn dont le Bluetooth s'annonce sous le nom
> `Rower(XXXX)`. Les autres modèles Skandika n'ont pas été essayés et utilisent peut-être un autre protocole.

## Ce que fait l'appli

- **Séance guidée** : phases, temps restant, cadence à tenir, bips au rythme demandé, message quand tu t'écartes de la cible.
- **Départ calé** : un coup de rame réveille la console, puis décompte 3, 2, 1. Les coups comptent à partir du top.
- **Mesures en direct** : cadence, coups, distance, calories. Si le Bluetooth coupe, l'appli se reconnecte sans perdre la séance.
- **Préparation par une IA** : elle écrit la séance dans un Google Sheet, l'appli la lit.
- **Enregistrement** : sur le téléphone, dans le Google Sheet et dans Santé Connect. Sans réseau, l'envoi se fait plus tard.
- **Suppression** : une séance de test s'efface du téléphone, du Google Sheet et de Santé Connect, après confirmation.
- **Mises à jour** : l'appli vérifie à chaque ouverture et propose d'installer la nouvelle version.

Elle marche aussi sans IA ni Google Sheet, en séance libre.

## Installation

Il faut Android 9 ou plus.

1. Télécharge `rameur.apk` depuis la [dernière version](../../releases/latest) et ouvre-le.
2. Autorise l'installation d'applis inconnues quand Android le demande.
3. Ferme Kinomap, rame quelques coups pour réveiller la console, puis appuie sur **Démarrer cette séance**.
4. Accepte « Appareils à proximité ». N'associe pas le rameur dans les réglages Bluetooth : aucun code PIN n'est nécessaire.

## Les connecteurs

### Santé Connect

Dans l'onglet **Réglages** de l'appli : **Autoriser Santé Connect**. Elle y écrit la durée, la distance et les calories, et n'y lit rien.
Sous Android 13 ou plus ancien, installe d'abord Santé Connect depuis le Play Store.

### Google Sheet

À faire une fois, plus simple sur un ordinateur, avec le compte Google que l'IA utilisera.

1. Crée un Google Sheet, puis **Extensions > Apps Script**. Colle [`google-sheet/Code.gs`](google-sheet/Code.gs) et enregistre.
2. Exécute la fonction **installer** et accepte les autorisations. Les onglets se créent tout seuls.
3. **Déployer > Nouveau déploiement > Application Web**, exécuter en tant que **Moi**, accès **Tout le monde**. Copie l'adresse.
4. Recharge le Sheet, menu **Rameur > Code de liaison**, colle l'adresse.
5. Colle le code obtenu dans l'onglet **Réglages** de l'appli.

Le code de liaison donne accès aux séances : ne le partage pas.

| Onglet | Écrit par | Contenu |
|---|---|---|
| Programme | l'IA | une ligne par séance, avec sa structure en JSON |
| Séances | l'appli | une ligne par séance faite |
| Phases | l'appli | le détail, une ligne par phase |
| Mode d'emploi | le script | les consignes pour l'IA |

### L'IA qui prépare les séances

Pensé pour Muse, de Meta, mais toute IA capable de lire et d'écrire dans un Google Sheet convient. Active son connecteur
**Google Sheets** (et **Google Drive** si elle a besoin de chercher le fichier), puis dis-lui :

> Ouvre mon Google Sheet Rameur, lis l'onglet Mode d'emploi, puis prépare ma séance dans l'onglet Programme.

Exemple de structure :

```json
[
  { "nom": "Échauffement", "duree": "3:00", "cadence": [18, 20], "consigne": "Facile, respiration calme." },
  { "repeter": 4, "blocs": [
    { "nom": "Sprint", "duree": "0:30", "cadence": [28, 30] },
    { "nom": "Repos", "duree": "1:00" }
  ] },
  { "nom": "Retour au calme", "duree": "2:00", "cadence": [16, 18] }
]
```

## Protocole Bluetooth

Service `fff0`, tout passe par le canal `fff6` (écriture sans réponse et notifications).

1. L'appli envoie `ff aa ec`.
2. La console répond `fc` + un code `C` sur 4 octets + `ec`.
3. L'appli répond `ff bb` + `R` sur 4 octets + `ec`, avec `R = 6 × C + 0x123456`.
4. La console accepte par `fc aa ec`.
5. L'appli envoie `ff fd 09 06 ec` chaque seconde pour lire les mesures.

Le décodage est dans [`Protocole.kt`](app/src/main/java/fr/pickledev/rameur/Protocole.kt), vérifié sur des trames réelles
dans [`ProtocoleTest.kt`](app/src/test/java/fr/pickledev/rameur/ProtocoleTest.kt). Les unités de distance (10 m) et de
calories (0,1 kcal) sont déduites des mesures. Ne lis pas le canal `fff5` : il déclenche une demande de code PIN.

## Développement

L'écran est une page web locale, `app/src/main/assets/page.html`. Kotlin s'occupe du Bluetooth, du réseau, de Santé Connect
et des mises à jour. GitHub Actions teste et compile l'APK à chaque envoi :

- `main` publie une version, que l'appli propose d'installer ;
- `appli` publie une préversion, que l'appli ignore.

Android n'installe une mise à jour que si la signature est la même. Elle vient des secrets `SIGNATURE_BASE64` et
`SIGNATURE_MOT_DE_PASSE` du dépôt. Si tu reprends le projet, utilise ta propre clé et change `DEPOT` et `ADRESSE_APK` dans `MiseAJour.kt`.

## Évolutions envisagées

- d'autres connecteurs que Google Sheet et Santé Connect ;
- Claude pour préparer et analyser les séances ;
- Home Assistant ;
- des graphes en direct pendant la séance.
