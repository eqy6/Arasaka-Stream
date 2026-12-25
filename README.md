# Arasaka

Catalogue de films, séries et animés en français, pour **Android TV**, **téléphone Android** et **PS4** (homebrew).
L'app lit les pages d'un site de streaming DLE (adresse détectée automatiquement) et d'Anime-Sama pour les animés, et présente
le contenu dans une interface pensée pour la télécommande ou la manette.

> Projet personnel. L'app n'héberge ni ne fournit aucun contenu : elle affiche des pages publiques et ouvre leurs
> lecteurs. Chacun est responsable de l'usage qu'il en fait selon la loi de son pays.

## Fonctionnalités

- Profils (« Qui regarde ? »), avatars, langue par défaut VF / VOSTFR.
- Accueil avec bandeau « À la une », rangées, Reprendre, Ma liste, épisodes vus.
- Films, séries, animés, genres, recherche sur les deux sites, films vus.
- Présence Discord (facultative) : titre, épisode et affiche. Le SDK Discord n'est pas dans le dépôt : sans
  `app/libs/discord_partner_sdk.aar`, l'app se compile sans la présence.
- Fiches : synopsis, infos, lecteurs, saisons, épisodes par langue.
- Adresse du site détectée automatiquement au lancement (le domaine change souvent).
- **Android** : lecteur intégré (WebView) avec bloqueur de pubs et de redirections.
- **PS4** : interface native en C++/SDL2 ; la lecture s'ouvre dans le navigateur de la console (intégré à l'app).

## Android (TV et téléphone)

Kotlin + Jetpack Compose. Deux APK séparés grâce aux saveurs Gradle `tv` et `mobile`.

Prérequis : JDK 25, Android SDK (plateforme 37), Gradle via le wrapper.

```powershell
.\gradlew.bat assembleTvRelease assembleMobileRelease
```

- TV : `app/build/outputs/apk/tv/release/app-tv-release.apk` (paquet `com.tvstream.app`)
- Téléphone : `app/build/outputs/apk/mobile/release/app-mobile-release.apk` (paquet `com.tvstream.app.mobile`)

Tests : `.\gradlew.bat testTvDebugUnitTest`

## PS4 (homebrew, console jailbreakée avec GoldHEN)

Code dans `ps4/` : C++17, SDL2 (rendu logiciel), stb_image / stb_truetype, libSceHttp.

Prérequis, dans un dossier `ps4-dev` placé **à côté** du dossier du projet (ou indiqué par la variable `PS4_DEV`) :

- [OpenOrbis PS4 Toolchain](https://github.com/OpenOrbis/OpenOrbis-PS4-Toolchain) v0.5.4 (llvm-18) → `ps4-dev/OpenOrbis/PS4Toolchain`
- LLVM 18 → `ps4-dev/LLVM`
- .NET (n'importe quelle version récente) pour `PkgTool`

```bash
cd ps4
bash build_ps4.sh          # → ps4/build/ps4/Arasaka.pkg
```

Installer le `.pkg` avec le Package Installer de GoldHEN.

Version de test sur PC (même code, SDL2 + WinHTTP, Visual Studio) : `ps4\build_pc.bat`, puis lancer
`build\pc\Arasaka.exe` depuis le dossier `ps4` (flèches, Entrée = Croix, Échap = Rond). `ARASAKA_PS4SIM=1` reproduit
le rendu logiciel de la PS4.

## Licences des éléments tiers

- `ps4/third_party/stb_*.h` : domaine public / MIT (Sean Barrett).
- `ps4/assets/fonts/Gontserrat-Regular.ttf` : SIL Open Font License (voir `OFL.txt`).
- Le logo « Arasaka » vient de l'univers Cyberpunk (CD Projekt RED) et les images d'avatars ne sont pas libres de droits :
  à remplacer avant toute diffusion publique.
