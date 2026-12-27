# Jaweb — CI/CD, Docker, Selenium et Railway

Ce guide prépare trois services séparés : l’API Spring Boot, l’interface React servie par Nginx, et MongoDB. Le frontend utilise son origine courante (`window.location.origin`) pour les liens de partie et `/api` est relayé par Nginx vers le backend. Cela évite de publier une IP locale ou de reconstruire le frontend à chaque changement de domaine.

## Variables d’environnement

| Variable | Service | Valeur |
|---|---|---|
| `PORT` | Backend et frontend | Fourni par Railway ; Spring Boot et Nginx l’écoutent sur `0.0.0.0`. Ne pas le fixer dans Railway. |
| `SPRING_DATA_MONGODB_URI` | Backend | URI MongoDB privée contenant la base `jaweb_db`. |
| `CORS_ALLOWED_ORIGINS` | Backend | Origines exactes autorisées, séparées par des virgules. L’ancien alias `JA_WEB_CORS_ALLOWED_ORIGINS` reste accepté. |
| `JA_WEB_ADMIN_KEY` | Backend | Clé d’administration. Le repli `admin123` n’existe que dans le profil local `dev`. |
| `VITE_API_URL` | Build du frontend | Facultatif ; vide par défaut pour utiliser la même origine et le proxy `/api`. Une URL explicite est prise en charge si le frontend appelle directement une API distincte. |
| `API_PROXY_URL` | Frontend conteneurisé | URL de l’API que Nginx relaie. Compose utilise `http://backend:8080`; sur Railway, indiquez l’URL publique HTTPS du service backend. |

Ne mettez jamais les URI MongoDB ou la clé admin dans le dépôt. Sur un site public, `admin123` est une clé faible : remplacez-la par une valeur longue et unique dans les variables privées Railway. L’accès local `admin123` reste inchangé avec le profil `dev`.

## Démarrage reproductible avec Docker Compose

Prérequis : Docker Desktop avec le plugin `docker compose`.

À la racine du dépôt :

```powershell
docker compose up --build -d
docker compose ps
```

Ouvrez `http://localhost:5173`. L’API est aussi accessible sur `http://localhost:8080`; MongoDB est publié uniquement sur le loopback du PC au port `27018` (configurable avec `MONGODB_PORT`) et ses données persistent dans le volume `jaweb-mongodb`. L’admin local est `admin123`.

Arrêter les services sans effacer les données :

```powershell
docker compose down
```

Pour réinitialiser les données de démonstration MongoDB, supprimez explicitement le volume local :

```powershell
docker compose down -v
```

## Tests Selenium locaux (Windows PowerShell)

Installez Chrome ou Chromium et Python 3.10+. Selenium Manager récupère le pilote navigateur compatible lors du premier lancement si nécessaire.

```powershell
py -m venv .venv-e2e
.\.venv-e2e\Scripts\Activate.ps1
python -m pip install -r e2e-selenium\requirements.txt
docker compose up --build -d
$env:E2E_BASE_URL = "http://127.0.0.1:5173"
$env:E2E_ADMIN_PASSWORD = "admin123"
pytest -c e2e-selenium\pytest.ini e2e-selenium --junitxml=e2e-selenium\artifacts\junit.xml
```

Les tests vérifient l’accueil et la navigation Quiz/Cours, l’accès à l’interface CRUD admin et le chargement d’un lien joueur. En cas d’échec, les captures PNG sont enregistrées sous `e2e-selenium/artifacts/screenshots/`; le rapport JUnit est `e2e-selenium/artifacts/junit.xml`.

## GitHub Actions

`.github/workflows/ci-cd.yml` s’exécute sur chaque push et pull request. Il compile le backend Java 17, construit le frontend avec `npm ci`, construit les images avec `docker compose build`, démarre l’application et lance Selenium headless. Les rapports et captures sont joints au workflow sous **Artifacts**.

Après un push sur `main` et la réussite des tests, le job `publish` pousse :

```text
ghcr.io/<owner>/jaweb-backend:latest
ghcr.io/<owner>/jaweb-frontend:latest
```

Les mêmes images sont aussi étiquetées avec le SHA du commit. Pour les importer dans Railway, rendez les packages GHCR publics ou configurez les identifiants de registre dans Railway.

## Déploiement Railway depuis GHCR

### 1. Publier le dépôt

Si le dossier local n’est pas encore rattaché à un dépôt GitHub, créez d’abord un dépôt vide sur GitHub, puis exécutez à la racine :

```powershell
git init
git add .
git commit -m "Prepare Jaweb for cloud deployment"
git branch -M main
git remote add origin https://github.com/<OWNER>/<REPOSITORY>.git
git push -u origin main
```

Remplacez `<OWNER>` et `<REPOSITORY>` par le dépôt réellement créé. Chaque push ultérieur sur `main` relance CI et publie les images GHCR si les tests passent.

### 2. Créer le service MongoDB Railway

Dans le projet Railway, ajoutez un service MongoDB (image `mongo:7`), définissez un volume persistant monté sur `/data/db`, et créez des variables privées pour `MONGO_INITDB_ROOT_USERNAME`, `MONGO_INITDB_ROOT_PASSWORD` et `MONGO_INITDB_DATABASE=jaweb_db`. N’exposez pas le port MongoDB au réseau public. Relevez le domaine privé généré par Railway pour le service.

### 3. Créer le service Backend

Ajoutez un service depuis une image Docker GHCR et choisissez `ghcr.io/<OWNER>/jaweb-backend:latest` (ou un tag SHA pour figer une version). Configurez les variables Railway suivantes :

```text
SPRING_PROFILES_ACTIVE=prod
SPRING_DATA_MONGODB_URI=mongodb://<MONGO_USER>:<MONGO_PASSWORD_URL_ENCODED>@<MONGO_PRIVATE_HOST>:27017/jaweb_db?authSource=admin
JA_WEB_ADMIN_KEY=<LONGUE_CLE_ADMIN_UNIQUE>
CORS_ALLOWED_ORIGINS=https://<DOMAINE_FRONTEND_RAILWAY>
```

Encodez les caractères spéciaux du mot de passe MongoDB dans l’URI. Laissez Railway fournir `PORT`. Sous **Networking**, générez un domaine HTTPS public et vérifiez `https://<DOMAINE_BACKEND_RAILWAY>/api/quizzes` (réponse attendue : `200`).

### 4. Créer le service Frontend

Ajoutez un autre service depuis `ghcr.io/<OWNER>/jaweb-frontend:latest` (ou le même tag SHA). Définissez :

```text
API_PROXY_URL=https://<DOMAINE_BACKEND_RAILWAY>
```

Laissez Railway fournir `PORT`, puis générez un domaine HTTPS. La variable `API_PROXY_URL` configure le proxy Nginx au démarrage ; les appels navigateur restent sur l’origine frontend, le QR et les liens `/play?pin=...` utilisent donc automatiquement le domaine HTTPS ouvert. Il n’est pas nécessaire de rebuild pour injecter l’URL frontend dans le JavaScript.

Actualisez `CORS_ALLOWED_ORIGINS` du backend avec l’origine exacte, sans chemin ni slash final, par exemple `https://jaweb-production.up.railway.app`. Redéployez le backend après cette modification.

### 5. Vérifier le site public

1. Ouvrez `https://<DOMAINE_FRONTEND_RAILWAY>` depuis le PC et un téléphone en Wi-Fi différent ou en 4G/5G.
2. Connectez-vous à l’admin avec la clé configurée dans `JA_WEB_ADMIN_KEY`.
3. Lancez un quiz et scannez son QR depuis le téléphone.
4. Vérifiez le catalogue et les sessions depuis le domaine public backend.

Le lien public à remettre est l’URL HTTPS du frontend Railway. Aucun tunnel local ni IP privée n’est requis.
