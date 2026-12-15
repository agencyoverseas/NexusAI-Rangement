# NexusAI Rangement — by NexusAI Agency

**v2 : interface tableau de bord (noir + magenta), 5 onglets : Accueil · Ranger · Doublons · Historique · Réglages.**

Appli Android (11+) qui range le téléphone :
- **Musique** (dossier Music) : par genre — Bouyon, Dancehall, Kompa, Zouk, Rap FR, Rap US, Soca, Latino - Funk, Afro, Variété FR, Divers, A classer.
- **Photos & vidéos** (DCIM, Pictures) : par année puis mois (ex. `DCIM/2024/03-Mars`).
- **Téléchargements** (Download) : par type (PDF, Word, Excel, PowerPoint, APK, Zip, Images, Audio, Vidéos, Autres).
- **Fichiers en vrac** à la racine du téléphone : par type, dans `Documents rangés`.
- Ou **un dossier précis**, rangé comme musique, photos ou documents.

Supprime les doublons (contenu identique, ou même artiste + titre + durée en gardant la meilleure qualité),
les fichiers abîmés / incomplets et les fichiers vides. Rien n'est modifié avant d'appuyer sur **Appliquer**.
Garde-fou : si plus de 5 % des sons paraissent abîmés, ils vont dans `_A_VERIFIER` au lieu d'être supprimés.

Ne touche jamais : `Android/`, les dossiers d'applis, les dossiers de projets à la racine.

## Construire l'APK
Pousser ce dossier sur GitHub : l'action **Build APK NexusAI Rangement** fabrique l'APK et le publie
dans l'onglet **Releases** du dépôt (fichier `NexusAI-Rangement.apk`, téléchargeable depuis le téléphone).

## Liste artistes → genres
Modifiable dans l'appli (Réglages → Artistes & genres), une ligne par artiste : `Kim = Zouk`.
La liste de départ est dans `app/src/main/res/raw/artistes.txt`.
