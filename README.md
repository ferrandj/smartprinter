# SmartPrinter

Mini-application Android qui remplace l'application HP officielle pour les
**imprimantes HP réseau compatibles LEDM/CDM** (dont HP+ / Instant Ink), en parlant **uniquement au
réseau local**. Aucun compte HP, aucun cloud, aucune donnée envoyée dehors.

Code écrit de zéro (Java natif, aucune dépendance, 41 Ko d'APK), à partir des
protocoles réseau publics ou observés de ces imprimantes : LEDM
(`/DevMgmt/*.xml`), CDM (`https://<ip>/cdm/…`), eSCL (scan) et IPP
(impression). Aucun code repris d'un autre projet.

## Installer

1. Récupérer `SmartPrinter.apk` sur le téléphone.
2. L'ouvrir, autoriser l'installation depuis cette source si Android le demande.
3. Être sur le **même Wi-Fi** que l'imprimante (pas en données mobiles, pas
   derrière un VPN qui isole le réseau local).
4. Au premier lancement, saisir l'adresse IP locale de l'imprimante
   (par exemple `192.168.1.50`, à remplacer par la vraie adresse).
   Aucune adresse n'est intégrée au code. Penser à la réserver dans la
   box (bail DHCP statique), sinon elle peut changer.

APK signé avec une clé de debug locale : normal pour un usage personnel, pas
une version Play Store.

## Ce que fait l'application

- **Accueil** : modèle, numéro de série, firmware, état, alertes, niveaux
  d'encre noir/couleur avec pages restantes quand le firmware les donne,
  compteurs de pages, solde Instant Ink reconstitué.
- **Scan** : vitre ou chargeur, 200/300/600 dpi, couleur ou gris, PDF ou
  JPEG, enregistré dans `Téléchargements / SmartPrinter Scans`, puis partage proposé.
- **Imprimer** : PDF ou image, en **IPP direct** vers l'imprimante, ou via le
  **framework d'impression d'Android** en repli si le firmware refuse le direct.
- **Diagnostic** : teste LEDM, CDM, eSCL et IPP, affiche les réponses brutes,
  rapport copiable et partageable. C'est ce rapport qu'il faut envoyer si un
  écran reste vide.
- **Réglages** : IP, forfait Instant Ink, report maximal, jour de
  renouvellement, recalage du compteur.

## Instant Ink, honnêtement

Le solde officiel n'existe que dans le cloud HP. En local, on peut seulement
le **reconstituer** si le firmware expose le compteur cumulé d'abonnement
(`SubscriptionImpressions`, côté LEDM) : pages utilisées depuis le début du
cycle, forfait + report, reste. Il faut donc renseigner le forfait et recaler
une fois sur le portail HP, puis remettre le compteur de début de cycle à
chaque renouvellement.

Si le firmware ne parle plus que CDM (fréquent sur les HP+ récents, HP a
supprimé LEDM sur plusieurs modèles), ce compteur n'est probablement pas
exposé : l'application le dit clairement au lieu d'inventer un chiffre.

## Sécurité

- Lecture seule, sauf le scan et l'impression que tu lances toi-même.
- Jamais de redémarrage, de reset réseau ni d'effacement, même si l'API CDM
  non authentifiée les expose.
- Le certificat auto-signé de l'imprimante n'est accepté que pour l'adresse
  configurée dans les réglages.
- LEDM, eSCL et IPP sont en HTTP sur le réseau local : il n'existe pas de
  version chiffrée de ces endpoints. CDM reste en HTTPS.
- **Ne coupe pas l'accès Internet de l'imprimante** : HP+ et Instant Ink
  finissent par bloquer l'impression si elle ne peut plus joindre HP.
- **N'expose jamais l'imprimante directement sur Internet.**

## État des tests

Testé en local, **pas sur la vraie imprimante** (aucun test n'a encore été
fait dessus) :

- compilation complète, APK signé et vérifié (`apksigner verify`) ;
- **41 tests automatisés** (`test/run-tests.sh`) : parsers LEDM et CDM sur
  réponses d'exemple, cartouches, compteurs, alertes, JSON invalide, calcul
  Instant Ink, flux de scan eSCL complet avec attente, IPP binaire
  (Get-Printer-Attributes et Print-Job), imprimante absente ;
- fausse imprimante en mémoire pour ces tests, et une version serveur HTTP
  (`test/fausse_imprimante.py`) pour tester depuis un autre poste.

Non testé :

- **émulateur Android** : impossible sur la VM de développement, pas de
  `/dev/kvm` (aucune accélération matérielle) et ressources partagées limitées. L'interface
  n'a donc pas été vue tourner ;
- **une vraie imprimante** : on ne sait pas encore si son firmware parle LEDM,
  CDM ou les deux, si eSCL accepte ces réglages tels quels, ni si l'IPP direct
  accepte le PDF. Les parsers sont volontairement tolérants et l'écran
  Diagnostic est là pour ajuster à partir des vraies réponses.

Risques connus : structure XML/JSON différente selon le firmware, pages
restantes CDM parfois données en bornes (« moins de 100 »), scan multi-pages
au chargeur non géré (une page à la fois), pas d'options d'impression fines
(recto verso, qualité, bac) en IPP direct, images converties en JPEG.

## Compiler

Prérequis : JDK 17, SDK Android (platform 34, build-tools 34). Pas de Gradle.

```sh
./build.sh          # produit SmartPrinter.apk
./test/run-tests.sh # 41 tests locaux
```

Les chemins se surchargent par `JAVA_HOME`, `ANDROID_JAR` et `BUILD_TOOLS`.

## Structure

```
src/app/smartprinter/
  MainActivity.java   interface (français, 5 écrans)
  PrinterApi.java     lecture LEDM + CDM, parsers tolérants
  Escl.java           scan eSCL
  Ipp.java            client IPP 1.1 (RFC 8010/8011)
  Net.java            HTTP/HTTPS maison, certificat local encadré
test/                 tests, fausse imprimante
```
