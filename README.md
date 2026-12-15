# NexusAI Rangement — by NexusAI Agency

**v3 : 5 onglets — Accueil · Nettoyer · Applis · Fichiers · Plus.** Android 11+ (toutes marques).

- **Nettoyer** : caches de toutes les applis, fichiers à 0 octet, dossiers vides, restes d'applis désinstallées, APK, journaux, miniatures, médias WhatsApp / Telegram / Snapchat. Analyse avec Pause / Annuler / arrière-plan.
- **Doublons** : copies exactes (tout le téléphone), photos similaires, musique, photos floues et captures.
- **« À supprimer »** : tout passe par une corbeille (NexusAI/.corbeille), restaurable à sa place d'origine, vidage auto réglable.
- **Applis** : taille, dernière utilisation, RAM, batterie, permissions, sécurité (applis crackées / hors store / mouchards), bloquer en fond et au démarrage, geler, forcer l'arrêt, désinstaller avec sauvegarde APK dans NexusAI/Coffre et réinstallation.
- **Boost RAM** rapide ou intelligent, Mode Jeu, boost auto au-delà d'un seuil, widget écran d'accueil.
- **Fichiers** : explorateur avec sélection multiple, déplacer / copier (carte SD comprise), renommer, partager, recherche globale, coffre-fort à code, compression, rangement des captures, carte du stockage.
- **Contrôle total sans root** grâce à Shizuku (installation guidée dans l'appli). Sans Shizuku : mode limité.
- **Mises à jour** : l'appli vérifie le dépôt public `NexusAI-Rangement-releases` à l'ouverture et une fois par jour. Le message du commit = nouveautés affichées ; `[obligatoire]` dans le message force la mise à jour.

## Publier une version
Pousser sur `main` : l'action construit l'APK, crée la release `v3.0.N` ici, et la copie dans
`NexusAI-Rangement-releases` si le secret `RELEASES_TOKEN` existe.

## Liste artistes → genres
Modifiable dans l'appli (Réglages → Artistes & genres), une ligne par artiste : `Kim = Zouk`.
La liste de départ est dans `app/src/main/res/raw/artistes.txt`.
