# Jaweb

Jaweb est un jeu de quiz multijoueur avec Spring Boot, MongoDB et React/Vite. La navigation propose cinq catégories informatiques pour les quiz et une section Cours regroupant quatre domaines et leurs supports PDF. Chaque catégorie de quiz ouvre une fenêtre de sélection ; choisir un quiz ouvre une salle animateur avec un PIN et un QR code. Les joueurs peuvent rejoindre depuis Safari ou Chrome, répondre en direct et voir leur score. Les questions supportent le choix unique, le classement et l’identification d’une réponse piège. En fin de partie, le classement est accompagné de l’historique détaillé des réponses et des points gagnés ; les corrections restent masquées pendant le jeu. Une ambiance sonore synthétique, activable au clic et désactivée par défaut, suit le compte à rebours via l’API audio locale du navigateur. Les mises à jour de salle utilisent Server-Sent Events (SSE).

Au premier démarrage, le seeder ajoute cinq quiz (un par catégorie, cinq questions et dix secondes par question), quatre cours et un support PDF de démonstration par catégorie de cours. Les supports sont conservés dans MongoDB GridFS et leurs métadonnées dans la collection `courses`. Les anciens quiz de démonstration génériques fournis par Jaweb sont remplacés ; les quiz personnalisés sont conservés.

## Prérequis

- Java 17+
- Maven 3.9+
- Node.js et npm
- MongoDB Community Server (par défaut `mongodb://localhost:27017/jaweb_db`)
- Pour le déploiement public : Railway et un service MongoDB accessible en privé

## Démarrage local (PowerShell)

Ouvrez trois terminaux à la racine du projet.

1. Démarrez MongoDB, si le service Windows existe :

   ```powershell
   Start-Service MongoDB
   ```

2. Démarrez le backend :

   ```powershell
   Set-Location "$HOME\Desktop\Jaweb\backend"
   mvn spring-boot:run -Dspring-boot.run.profiles=dev
   ```

   Le profil par défaut est `dev` pour garantir le test local : si `JA_WEB_ADMIN_KEY` est absent, le mot de passe est `admin123` et ce repli est signalé au démarrage. Une variable définie remplace toujours ce mot de passe. Le Dockerfile active explicitement `prod` ; en production, sans `JA_WEB_ADMIN_KEY`, l’authentification est désactivée. L’API écoute sur le port `PORT` ou `8080`. MongoDB se configure via `SPRING_DATA_MONGODB_URI` (`MONGODB_URI` reste accepté comme alias).

3. Démarrez l’interface :

   ```powershell
   Set-Location "$HOME\Desktop\Jaweb\frontend"
   npm install
   npm run dev
   ```

   Sur le PC, ouvrez `http://localhost:5173`. Le proxy Vite envoie `/api` vers le backend local et le QR code utilise l’origine courante de la page. Pour Docker ou le cloud, utilisez le proxy Nginx et les étapes de [README-devops.md](./README-devops.md).

4. Ouvrez une catégorie, choisissez un quiz et partagez le QR/PIN. La connexion admin discrète est dans l’en-tête ; l’authentification réussie ouvre la page `/admin`.

## Tunnel temporaire depuis 4G/5G (ngrok)

Cette option sert uniquement aux essais rapides ; les URL gratuites peuvent changer au redémarrage. Pour une URL stable le jour de la soutenance, utilisez plutôt le déploiement cloud ci-dessous.

MongoDB et les deux serveurs restent sur le PC. Il faut deux URL de tunnel : une pour l’API et une pour Vite. L’URL du QR doit être celle du tunnel frontend, tandis que le frontend appelle l’URL HTTPS du tunnel backend. Les URL gratuites peuvent changer à chaque lancement.

1. Démarrez MongoDB. Dans un premier terminal, lancez le backend :

   ```powershell
   Set-Location "$HOME\Desktop\Jaweb\backend"
   $env:SPRING_PROFILES_ACTIVE = "dev"
   $env:JA_WEB_ADMIN_KEY = "<MOT-DE-PASSE-FORT-POUR-LE-TEST-PUBLIC>"
   mvn spring-boot:run
   ```

2. Dans un second terminal, exposez le backend et copiez l’URL HTTPS donnée par ngrok (ex. `https://jaweb-api-abc.ngrok-free.app`) :

   ```powershell
   ngrok http 8080
   ```

3. Dans un troisième terminal, démarrez Vite avec l’URL API du tunnel :

   ```powershell
   Set-Location "$HOME\Desktop\Jaweb\frontend"
   $env:VITE_API_URL = "https://<URL-HTTPS-BACKEND-NGROK>"
   npm run dev -- --port 5173 --strictPort
   ```

4. Dans un quatrième terminal, exposez l’interface et copiez son URL HTTPS :

   ```powershell
   ngrok http --host-header=rewrite 5173
   ```

5. Arrêtez temporairement Vite et le backend avec `Ctrl+C`, puis relancez-les avec les URL exactes obtenues. Dans le terminal backend, remplacez `<URL-HTTPS-FRONTEND-NGROK>` par l’origine HTTPS complète, sans chemin :

   ```powershell
   Set-Location "$HOME\Desktop\Jaweb\backend"
   $env:SPRING_PROFILES_ACTIVE = "dev"
   $env:JA_WEB_ADMIN_KEY = "<MOT-DE-PASSE-FORT-POUR-LE-TEST-PUBLIC>"
   $env:CORS_ALLOWED_ORIGINS = "https://<URL-HTTPS-FRONTEND-NGROK>"
   mvn spring-boot:run
   ```

   Dans le terminal frontend :

   ```powershell
   Set-Location "$HOME\Desktop\Jaweb\frontend"
   $env:VITE_API_URL = "https://<URL-HTTPS-BACKEND-NGROK>"
   npm run dev -- --port 5173 --strictPort
   ```

   Laissez les deux terminaux ngrok ouverts. Ouvrez l’URL frontend ngrok sur le téléphone en 4G/5G, créez une salle et scannez le QR. L’origine CORS doit correspondre exactement au domaine frontend. Après le test, arrêtez les tunnels et remplacez le mot de passe admin si nécessaire.

Le backend accepte localhost et `127.0.0.1` en HTTP pour le développement. `JA_WEB_CORS_ALLOWED_ORIGINS` ajoute une ou plusieurs origines exactes, séparées par des virgules, sans retirer ces origines locales ; configurez-y le domaine HTTPS exact du frontend en public. CORS autorise `GET`, `POST`, `PUT`, `DELETE`, `OPTIONS` ainsi que les en-têtes `Content-Type`, `Authorization`, `X-Admin-Key` et `Accept`. Les opérations d’administration acceptent un jeton Bearer obtenu par `/api/admin/auth` ou la clé configurée dans `X-Admin-Key`.

La variable CORS principale est `CORS_ALLOWED_ORIGINS` ; `JA_WEB_CORS_ALLOWED_ORIGINS` reste acceptée comme alias de compatibilité. Configurez l’origine HTTPS exacte du frontend dans le service backend public. Les origines localhost restent autorisées pour le développement.

Jaweb diffuse les changements de session par SSE et utilise aussi un polling de secours HTTP toutes les deux secondes pour rester synchronisé si un navigateur mobile ou un proxy/tunnel met en tampon le flux `text/event-stream`. Aucun WebSocket/STOMP ni `wss://` n’est nécessaire. Avec HTTPS, le navigateur sécurise automatiquement SSE et les appels de polling.

## API quiz et cours

- `GET /api/quizzes` : catalogue public ; `GET /api/admin/quizzes` : catalogue d’administration.
- `POST /api/quizzes`, `PUT /api/quizzes/{id}` et `DELETE /api/quizzes/{id}` : CRUD quiz protégé par le jeton admin. Les questions portent un champ `type` (`SINGLE_CHOICE`, `ORDER`, `TRAP`) et les questions d’ordre contiennent `correctOrder` (indices des options dans l’ordre attendu).
- `GET /api/courses` : catalogue public des cours et chapitres ; `GET /api/courses/{courseId}/chapters/{chapterId}/pdf` ouvre le support en lecture et `?download=true` force le téléchargement.
- `GET /api/admin/courses`, `POST /api/courses`, `PUT /api/courses/{id}` et `DELETE /api/courses/{id}` : CRUD cours protégé par le même jeton admin.
- `PUT /api/courses/{courseId}/chapters/{chapterId}/pdf` reçoit le champ multipart `file` (PDF, maximum 20 Mo) ; `DELETE` sur la même route retire le support. La suppression d’un chapitre, d’un cours ou le remplacement du PDF nettoie aussi le fichier GridFS correspondant.

Les anciennes collections `quizzes` et `game_sessions` restent utilisables. Aucun script de migration externe n’est nécessaire : les types absents d’anciens documents sont lus comme `SINGLE_CHOICE`, la durée reste fixée à dix secondes, et la collection `courses` ainsi que les collections GridFS sont créées automatiquement lors du seed. Les trois quiz de démonstration génériques précédents sont retirés au démarrage ; les autres quiz déjà créés sont préservés. Pour réafficher un ancien quiz personnalisé dont la catégorie ne correspond plus au catalogue, choisissez l’une des nouvelles catégories depuis l’administration.

## Ancienne configuration cloud (conservée à titre de référence)

> Cette procédure Atlas/Vercel est historique. Pour le déploiement actuel à trois services Railway, Docker Compose, GHCR et les variables correctes, suivez [README-devops.md](./README-devops.md).

### 1. MongoDB Atlas

1. Créez un cluster et une base `jaweb_db`.
2. Dans **Database Access**, créez un utilisateur dédié et un mot de passe fort. Encodez dans l’URI les caractères réservés du mot de passe.
3. Dans **Network Access**, autorisez la connexion sortante depuis Railway. `0.0.0.0/0` peut dépanner un test mais élargit l’accès réseau ; en production, préférez une connexion privée ou les adresses de sortie fixes disponibles pour votre offre.
4. Copiez l’URI SRV Atlas avec la base `jaweb_db`, de la forme :

   ```text
   mongodb+srv://<USER>:<PASSWORD_URL_ENCODED>@<CLUSTER>.mongodb.net/jaweb_db?retryWrites=true&w=majority
   ```

   Gardez cette URI dans les variables secrètes de l’hébergeur, jamais dans le dépôt.

### 2. Backend sur Railway

1. Créez un projet Railway lié à ce dépôt. Ajoutez un service depuis le dépôt, définissez **Root Directory** sur `/backend` et sélectionnez **Dockerfile** comme builder (`backend/Dockerfile`). Il compile sous Java 17/Maven et exécute le JAR sous un utilisateur non-root. Railway fournit `PORT`.
2. Dans les variables du service Railway, ajoutez :

   ```text
   SPRING_DATA_MONGODB_URI=mongodb+srv://<USER>:<PASSWORD_URL_ENCODED>@<CLUSTER>.mongodb.net/jaweb_db?retryWrites=true&w=majority
   JA_WEB_ADMIN_KEY=<SECRET_ADMIN_LONG_ET_UNIQUE>
   JA_WEB_CORS_ALLOWED_ORIGINS=https://<DOMAINE_FRONTEND_VERCEL>
   ```

   N’activez pas le profil `dev` en ligne ; `admin123` n’est alors pas utilisé. `SPRING_DATA_MONGODB_URI` est la variable privilégiée (`MONGODB_URI` est aussi accepté pour compatibilité).
3. Dans **Networking**, générez un domaine HTTPS Railway. Il reste associé au service tant que vous ne supprimez/régénérez pas le domaine. Vérifiez `https://<DOMAINE_BACKEND>/api/quizzes`.

### 3. Frontend sur Vercel

1. Importez le dépôt dans Vercel, définissez le dossier racine du projet sur `frontend`, la commande de build sur `npm run build` et le dossier de sortie sur `dist`.
2. Dans les variables d’environnement Production, ajoutez les URL réelles attribuées aux deux services :

   ```text
   VITE_API_URL=https://<DOMAINE_BACKEND_RAILWAY>
   VITE_PUBLIC_APP_URL=https://<DOMAINE_FRONTEND_VERCEL>
   ```

   Exemple de forme (à remplacer par vos domaines réels) : `VITE_API_URL=https://jaweb-api-production.up.railway.app`, `VITE_PUBLIC_APP_URL=https://jaweb.vercel.app`.
3. Après le premier déploiement Vercel, copiez son origine exacte, sans chemin ni slash final, dans Railway comme `JA_WEB_CORS_ALLOWED_ORIGINS`. Vérifiez les vraies valeurs des deux variables `VITE_*` dans Vercel, puis redéployez le frontend : Vite intègre ces valeurs au build.
4. `frontend/vercel.json` renvoie les routes vers `index.html`. L’ouverture directe de `/admin`, `/?pin=XXXXXX` et `/play?pin=XXXXXX` sur Safari charge React ; Jaweb lit le paramètre `pin` et utilise le flux SSE HTTPS avec polling de secours.
5. Ouvrez l’URL frontend HTTPS sur le PC, lancez une partie, puis scannez son QR depuis un téléphone en Wi-Fi différent ou en 4G/5G. Tous les joueurs utilisent la même URL publique fixe.

### Netlify en alternative à Vercel

Configurez le répertoire de base `frontend`, la commande `npm run build`, le répertoire publié `dist`, et les mêmes variables `VITE_API_URL` et `VITE_PUBLIC_APP_URL`. Dans Railway, autorisez l’origine HTTPS exacte du domaine Netlify dans `JA_WEB_CORS_ALLOWED_ORIGINS`. Pour une URL personnalisée fixe, associez votre domaine au site Netlify ou Vercel.

## API et contrôles

- `GET /api/quizzes` : catalogue public sans les bonnes réponses.
- `POST /api/admin/auth` : authentification admin ; les opérations admin utilisent le jeton Bearer émis (15 minutes).
- `GET /api/admin/quizzes`, `POST /api/quizzes`, `PUT /api/quizzes/{id}`, `DELETE /api/quizzes/{id}` : gestion protégée des quiz de cinq questions.
- `/api/sessions/{pin}/join`, `/start`, `/answers` et `/events` : lobby, jeu et flux SSE temps réel.
- Quand la partie est `FINISHED`, les joueurs incluent `answerHistory` (question, réponse donnée, correction attendue, statut et points gagnés) ; le détail n’est pas exposé dans les snapshots de partie active.

La durée de chaque question de la partie est de dix secondes. Le score récompense une bonne réponse et la rapidité, calculée sur cette durée de dix secondes. Les quiz et leurs questions sont sauvegardés dans MongoDB ; les sessions et scores sont persistés également.

## Validation

Depuis la racine du projet :

```powershell
Push-Location .\backend
mvn test
Pop-Location
Push-Location .\frontend
npm run build
Pop-Location
```

## Diagnostic rapide (PowerShell)

Avec MongoDB, le backend et Vite démarrés, vérifiez que le catalogue répond :

```powershell
Invoke-RestMethod http://localhost:8080/api/quizzes |
  Select-Object title, category, questionCount, pinCode
```

Vérifiez ensuite la connexion admin et l'accès protégé au catalogue :

```powershell
$admin = Invoke-RestMethod -Method Post `
  -Uri http://localhost:8080/api/admin/auth `
  -ContentType "application/json" `
  -Body '{"key":"admin123"}'
Invoke-RestMethod http://localhost:8080/api/admin/quizzes `
  -Headers @{ Authorization = "Bearer $($admin.token)" } |
  Select-Object title, category
```

Dans le navigateur, ouvrez `http://localhost:5173`, vérifiez que les trois catégories affichent un quiz, puis cliquez sur **Entrer** avec `admin123` et ouvrez `/admin`. Pour le téléphone depuis n’importe quel réseau, utilisez le domaine HTTPS configuré dans `VITE_PUBLIC_APP_URL` ; le QR et le bouton **Copier le lien** conduisent à `/?pin=XXXXXX`. La saisie manuelle du PIN reste affichée dans la salle.

Si le navigateur indique que l’API est inaccessible, contrôlez d’abord que l’URL configurée dans `VITE_API_URL` répond. Une réponse HTTP `401` à `/api/admin/auth` signifie que le mot de passe ne correspond pas à `JA_WEB_ADMIN_KEY` (ou au repli `admin123` si le backend est lancé avec le profil `dev` et que la variable est absente). Une réponse `503` sur cette route signifie que la clé admin n’est pas configurée hors `dev`. Une erreur réseau peut signaler une URL d’API incorrecte ou un refus CORS ; les erreurs MongoDB sur les routes API sont également renvoyées explicitement par le backend.
