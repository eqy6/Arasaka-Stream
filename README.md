<p align="center"><img src="docs/images/banniere.jpg" alt="Arasaka : films, séries et animés en français, sur téléphone, Android TV et PS4" width="100%"></p>

<p align="center">
  <a href="https://github.com/eqy6/Arasaka-Stream/releases/latest"><img alt="Télécharger pour téléphone et TV" src="https://img.shields.io/badge/T%C3%A9l%C3%A9phone%20et%20TV-T%C3%A9l%C3%A9charger-e8101a?style=for-the-badge"></a>
  <a href="https://github.com/eqy6/Arasaka-Stream/releases/tag/ps4-v2.0.8"><img alt="Télécharger pour PS4" src="https://img.shields.io/badge/PS4-T%C3%A9l%C3%A9charger-e8101a?style=for-the-badge"></a>
  <a href="https://github.com/iHaiDeeZ/OrbisWeb/releases/latest"><img alt="Télécharger OrbisWeb, nécessaire sur PS4" src="https://img.shields.io/badge/OrbisWeb-n%C3%A9cessaire%20sur%20PS4-2b2523?style=for-the-badge"></a>
</p>

Arasaka rassemble des films, des séries et des animés en français dans une seule app, pensée pour le doigt, la télécommande ou la manette.

**Installer :** [téléphone](#téléphone) · [Android TV](#android-tv) · [PS4](#ps4) · [regarder sur PS4](#regarder-un-film-ou-un-animé) · [OrbisWeb plante sur PS4](#orbisweb-plante-au-lancement-ce-34878-0)

> Projet personnel. L'app n'héberge et ne fournit aucun contenu : elle affiche des pages publiques et ouvre leurs lecteurs. Chacun est responsable de l'usage qu'il en fait selon la loi de son pays.

## Ce que fait l'app

- **Profils** : chacun a son avatar, sa langue (VF ou VOSTFR), sa liste et ses reprises.
- **Catalogue** : films, séries, animés, genres et recherche.
- **Suivi** : « Reprendre », épisodes et films déjà vus, bouton « Épisode suivant » au générique.
- **Alertes** (téléphone, tablette et TV) : nouvel épisode d'une série suivie, ou sortie d'un film annoncé dans « Prochainement ». Avec une notification sur téléphone et tablette.
- **Bandes-annonces** (téléphone, tablette et TV) : sur la fiche des films, séries et animés, quand il y en a une.
- **Passer l'intro** (téléphone, tablette et TV) : souvent trouvée toute seule pour les animés.
- **Lecteur suivant automatique** (téléphone, tablette et TV) : si un lecteur ne marche pas, l'app essaie le suivant.
- **Copie des profils par Wi-Fi** entre le téléphone et la TV.
- **Barre du bas au choix** (téléphone et tablette) : verre liquide ou couleur, avec plusieurs couleurs, dans Réglages > Apparence. Le vrai verre demande Android 13 ou plus.
- **Discord** (téléphone, tablette et TV) : affiche ce que tu regardes sur ton profil Discord, avec un lien vers Arasaka. Clique sur le rond Discord en haut à gauche pour l'activer.
- **Mises à jour** : l'app vérifie au lancement s'il y a une nouvelle version.

| | Téléphone | Android TV | PS4 |
|---|---|---|---|
| Commande | tactile | télécommande | manette |
| Lecture | dans l'app | dans l'app | dans OrbisWeb |
| Blocage des pubs | dans l'app | dans l'app | par OrbisWeb |
| Il faut | Android 9 ou plus | Android 9 ou plus | PS4 avec GoldHEN |

<p align="center"><img src="docs/images/ps4-profils.jpg" alt="Écran « Qui regarde ? » sur PS4" width="80%"></p>

## Téléphone

1. Télécharge **Arasaka-Mobile** (`.apk`) dans la [dernière version](https://github.com/eqy6/Arasaka-Stream/releases/latest).
2. Ouvre le fichier. Si Android le demande, autorise ton navigateur à installer des applications.
3. Appuie sur **Installer**.

## Android TV

Il te faut une clé USB et un explorateur de fichiers sur la TV.

1. Sur un PC ou un téléphone, télécharge **Arasaka-TV** (`.apk`) dans la [dernière version](https://github.com/eqy6/Arasaka-Stream/releases/latest).
2. Copie le fichier sur la clé USB, puis branche-la sur la TV.
3. Sur la TV, ouvre le Play Store et installe un explorateur de fichiers, par exemple **X-plore File Manager**.
4. Ouvre-le, va sur la clé USB et choisis le fichier Arasaka.
5. La TV bloque la première installation : ouvre les réglages proposés et autorise **l'explorateur de fichiers** à installer des applications. Reviens ensuite sur le fichier et installe-le.
6. À la première mise à jour, la TV demande la même autorisation pour **Arasaka** : accepte-la aussi. Tu n'auras plus besoin de la clé USB.

Si la TV n'ouvre pas les réglages toute seule, cherche « Sources inconnues » ou « Installer des applis inconnues » dans ses paramètres. L'endroit change selon la marque.

## PS4

### Ce qu'il faut

- Une PS4 jailbreakée avec **GoldHEN** lancé.
- Une clé USB en **exFAT**.
- **Arasaka** : [`Arasaka-PS4-v2.0.8.pkg`](https://github.com/eqy6/Arasaka-Stream/releases/tag/ps4-v2.0.8).
- **OrbisWeb** : le fichier `.pkg` de sa [dernière version](https://github.com/iHaiDeeZ/OrbisWeb/releases/latest) (environ 630 Mo).

[OrbisWeb](https://github.com/iHaiDeeZ/OrbisWeb) est un navigateur gratuit pour PS4, fait par iHaiDeeZ. Arasaka s'en sert pour lire les vidéos et bloquer les pubs.

### Installer

1. Copie les deux fichiers `.pkg` à la racine de la clé USB, sans les mettre dans un dossier.
2. Branche la clé sur la PS4 et lance GoldHEN.
3. Dans les réglages de la PS4, ouvre **Debug Settings**, puis **Game**, puis **Package Installer**.
4. Installe **OrbisWeb**, puis **Arasaka**.
5. Lance **OrbisWeb** une fois depuis l'écran d'accueil pour vérifier qu'il s'ouvre.
   - Il s'ouvre : ferme-le et continue.
   - Il plante avec l'erreur **CE-34878-0** : va tout en bas, à [OrbisWeb plante au lancement](#orbisweb-plante-au-lancement-ce-34878-0), puis reviens ici.
6. Ouvre **Arasaka**, crée ton profil et lance un film.

### Regarder un film ou un animé

Choisis un titre, puis un lecteur. Arasaka se ferme et la vidéo s'ouvre dans OrbisWeb.

**La toute première fois**, OrbisWeb prépare son bloqueur de pubs. Ça prend quelques minutes : laisse-le ouvert, la vidéo démarre ensuite toute seule.

**Avec un lecteur du site** (Lecteur 1, Lecteur 2…)

1. Ne touche à rien et attends : la vidéo se lance toute seule, en plein écran.
2. Si elle ne se lance pas, reviens dans Arasaka et choisis un autre lecteur.

**Avec le lecteur 1080p**

1. Appuie sur **Lire maintenant**.
2. Une page de pub s'ouvre. C'est normal : elle se ferme toute seule après environ 4 secondes. Si elle reste ouverte, ferme-la à la main.
3. De retour sur la page du film, lance la vidéo.
4. Vérifie la qualité : en haut à droite, ouvre **Lecteur** et choisis le lecteur **1080p**.

> [!WARNING]
> Ne choisis ni **4K** ni **Maximum**. Certains films sont proposés en 4K, et OrbisWeb rame énormément avec.

**Mettre en plein écran**

- Avec les lecteurs du site, c'est automatique.
- Avec le lecteur 1080p, appuie sur **Croix** sur la vidéo. Si ça ne suffit pas, utilise le bouton plein écran du lecteur, en général en bas à droite.

**Quitter OrbisWeb** : appuie sur **OPTIONS**, puis **Fermer l'application**. Passer directement à une autre app peut le faire planter.

### Mettre à jour

Arasaka vérifie à chaque lancement s'il y a une nouvelle version. Tu peux aussi le faire dans **Réglages > Version et mises à jour**.

L'app télécharge la mise à jour, demande à la PS4 de l'installer et se ferme. Si la PS4 refuse, le fichier est déjà sur la console, dans `/data/pkg` : installe-le avec le Package Installer de GoldHEN, en réglant sa source sur le disque interne. Pas besoin de clé USB.

## Compiler le projet

<details>
<summary>Android</summary>

Kotlin et Jetpack Compose. Il faut le JDK 25 et le SDK Android (plateforme 37).

```powershell
.\gradlew.bat assembleTvRelease assembleMobileRelease
.\gradlew.bat testTvDebugUnitTest
```

La présence Discord est facultative : sans `app/libs/discord_partner_sdk.aar`, l'app se compile sans elle.

</details>

<details>
<summary>PS4</summary>

C++17 et SDL2, dans le dossier `ps4/`. Il faut un dossier `ps4-dev` à côté du projet, avec :

- [OpenOrbis PS4 Toolchain](https://github.com/OpenOrbis/OpenOrbis-PS4-Toolchain) v0.5.4 dans `ps4-dev/OpenOrbis/PS4Toolchain`
- LLVM 18 dans `ps4-dev/LLVM`
- .NET, pour `PkgTool`

```powershell
pwsh ps4\build_ps4.ps1
```

Le fichier obtenu est `ps4/build/ps4/Arasaka.pkg`.

</details>

<details>
<summary>Licences des éléments tiers</summary>

- `ps4/third_party/stb_*.h` : domaine public ou MIT (Sean Barrett).
- `ps4/assets/fonts/Gontserrat-Regular.ttf` : SIL Open Font License (voir `OFL.txt`).
- Images et infos des films : TMDB. Ce produit utilise l'API de TMDB mais n'est ni approuvé ni certifié par TMDB.
- Le logo « Arasaka » vient de l'univers Cyberpunk (CD Projekt RED). Ce projet n'a aucun lien avec CD Projekt RED. Le logo et les avatars ne sont pas libres de droits.

</details>

## OrbisWeb plante au lancement (CE-34878-0)

**Le problème.** OrbisWeb se ferme tout de suite et la PS4 affiche l'erreur **CE-34878-0**. La cause que nous avons trouvée est un plugin de GoldHEN, `game_language.prx`, qui se charge dans toutes les apps et bloque OrbisWeb. Le bug est [signalé à son auteur](https://github.com/iHaiDeeZ/OrbisWeb/issues/34).

**La solution.** Arasaka peut le régler, sans PC :

1. Ouvre **Arasaka**, puis **Réglages** (l'icône tout à droite de la barre du haut).
2. Choisis **Réparer OrbisWeb**, puis **Réparer**.

   <img src="docs/images/ps4-reparer-1.png" alt="Ligne « Réparer OrbisWeb » dans les réglages" width="60%">

3. Choisis **Désactiver game_language.prx (conseillé)**.

   <img src="docs/images/ps4-reparer-2.png" alt="Fenêtre qui propose de désactiver game_language.prx" width="60%">

4. Ferme Arasaka et lance **OrbisWeb** depuis l'écran d'accueil. Il doit s'ouvrir.
5. Dans Arasaka, vérifie que **Réglages > Ouverture des vidéos** est sur **OrbisWeb**.

**À savoir :** ce plugin ne marchera plus dans tes jeux non plus. Une copie de ta liste de plugins est gardée. Pour revenir en arrière : **Réparer OrbisWeb > Réactiver les plugins désactivés**.

**Ça plante encore ?**

- Si d'autres plugins sont proposés, désactive-les aussi : l'un d'eux peut être en cause.
- Choisis **Réparer OrbisWeb > Voir l'erreur après un plantage**, puis [ouvre un ticket](https://github.com/eqy6/Arasaka-Stream/issues) avec une photo de l'écran.
- En attendant, choisis **Dans l'app** dans **Ouverture des vidéos**. Les films marchent, mais avec des pubs.
