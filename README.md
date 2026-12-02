# LED Voice Android

Application Android autonome pour contrôler le ruban Govee en local, sans PC ni API Cloud.

## Télécharger l’APK

Une fois la Release GitHub publiée, l’APK sera disponible dans [la dernière version publiée](https://github.com/ZBICARAMUL/led_voice_android/releases/latest), sous le nom `LED-Voice-Android-2.7.apk`. Le dépôt est privé : il faut être connecté et y avoir accès pour télécharger le fichier.

## Utilisation

1. Télécharger puis installer l’APK depuis [la dernière Release](https://github.com/ZBICARAMUL/led_voice_android/releases/latest).
2. Ouvrir **LED Voice**, autoriser le microphone et saisir l’adresse IPv4 du ruban.
3. Appuyer sur **Tester la LED (rouge)** pour vérifier la connexion au ruban.
4. Utiliser la roue de couleur et le curseur d’intensité, puis appuyer sur **Appliquer au ruban** pour envoyer la couleur choisie.
5. Appuyer sur **Démarrer l’écoute**, puis accepter la notification de service si Android la demande.
6. Le texte de statut montre la transcription libre en cours ou la dernière commande reconnue.
7. L’écoute continue écran verrouillé tant que la notification **LED Voice** est présente.
8. Pour arrêter, utiliser **Arrêter l’écoute** dans l’application ou dans la notification.

Le bouton **Tester le micro** arrête temporairement l’écoute et mesure le niveau audio pendant 3 secondes. Parle pendant le test, puis appuie de nouveau sur **Démarrer l’écoute**.
Pendant l’écoute, l’application utilise le micro intégré du téléphone et adapte le gain logiciel en limitant le niveau de crête pour éviter la saturation.

L’interface utilise un thème sombre. La roue permet de choisir la teinte et la saturation ; le curseur règle l’intensité. La couleur sélectionnée est mémorisée et n’est envoyée au ruban qu’après avoir appuyé sur **Appliquer au ruban**.

Le téléphone et le ruban doivent être connectés au même réseau local. Le modèle Vosk français est inclus dans l’APK ; il est extrait sur le téléphone au premier démarrage de l’écoute. Cette extraction peut prendre quelques secondes et nécessite environ 70 Mo d’espace libre, puis environ 300 Mo de mémoire pendant l’écoute.

## Commandes vocales

- « allume », « éteins »
- « violet », « rouge », « bleu », « vert », « orange », « blanc », « rose », « cyan »
- « luminosité à 30 pourcent »
- « augmente la lumière à 10 », « baisse la lumière à 20 »
- « lumière au maximum »
- « mirakourou » ou « mira coucou » pour la respiration violette
- « arrête la respiration », « mode normal »
- « mode musique » affiche que ce mode n’est pas commandable par l’API LAN du H612A

L’écoute utilise un service Android au premier plan, signalé par une notification persistante. Android doit autoriser le microphone et, selon la marque du téléphone, il peut être nécessaire de retirer l’application des optimisations de batterie. L’écoute continue consomme davantage de batterie.

## Compiler

Avec Android Studio, ouvrir ce dossier et compiler la variante `debug`.

En ligne de commande, avec Gradle, Java 17 et Android SDK (plateforme 35) installés :

```sh
./gradlew testDebugUnitTest assembleDebug
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

La reconnaissance Vosk utilise une grammaire locale limitée aux commandes de l’application afin de favoriser les mots-clés sans envoyer de voix sur Internet.

Le modèle Vosk français est distribué sous licence Apache 2.0 ; les dépendances Vosk Android et JNA sont également soumises à leurs licences respectives.
