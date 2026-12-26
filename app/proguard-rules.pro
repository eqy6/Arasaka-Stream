# Noms gardés : les rapports d'erreur restent lisibles
-dontobfuscate
# Fonctions appelées par les pages web (lecteurs, bande-annonce, recherche)
-keepclassmembers class * { @android.webkit.JavascriptInterface <methods>; }
-keepattributes JavascriptInterface,RuntimeVisibleAnnotations
# Présence Discord : appelée depuis le code natif, ou par son nom
-keep class com.tvstream.app.discord.DiscordNative { *; }
-keep class com.discord.** { *; }
-dontwarn org.jspecify.annotations.**
-dontwarn com.google.re2j.**
