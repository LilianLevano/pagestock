# Authentification : comment ça marche (PageStock)

Ce document explique tout le système d'authentification du projet : inscription, connexion, token JWT, vérification à chaque requête, rôles, déconnexion, et ce que fait Laravel de son côté. Chaque partie montre le vrai code du projet, puis l'explique.

La fin du document contient des **recettes** (« si on me demande de changer X, je touche à quoi ? ») et les **questions probables du jury**.

> Dans les extraits de code, j'ai retiré la Javadoc et les commentaires d'origine pour que ce soit plus court. Les marqueurs `// (1)`, `// (2)`… renvoient aux explications juste en dessous du code.

---

## Sommaire

1. [L'idée en 30 secondes](#1-lidée-en-30-secondes)
2. [Carte des fichiers](#2-carte-des-fichiers)
3. [Les notions à comprendre d'abord](#3-les-notions-à-comprendre-dabord)
4. [Configuration](#4-configuration)
5. [Le modèle : `User` et `Role`](#5-le-modèle--user-et-role)
6. [Inscription](#6-inscription)
7. [Connexion](#7-connexion)
8. [Une requête protégée (après la connexion)](#8-une-requête-protégée-après-la-connexion)
9. [Côté Laravel : protéger les pages](#9-côté-laravel--protéger-les-pages)
10. [Déconnexion](#10-déconnexion)
11. [Durées de vie : token JWT et session Laravel](#11-durées-de-vie--token-jwt-et-session-laravel)
12. [Comptes de test et création des admins](#12-comptes-de-test-et-création-des-admins)
13. [Récapitulatif des codes d'erreur](#13-récapitulatif-des-codes-derreur)
14. [Recettes : modifier un détail](#14-recettes--modifier-un-détail)
15. [Questions probables du jury](#15-questions-probables-du-jury)
16. [Limites connues](#16-limites-connues)
17. [Tester à la main avec Postman](#17-tester-à-la-main-avec-postman)

---

## 1. L'idée en 30 secondes

1. L'utilisateur se connecte **une seule fois** avec son e-mail et son mot de passe.
2. Spring vérifie le mot de passe (avec BCrypt) et renvoie un **token JWT** signé, plus le rôle (`USER` ou `ADMIN`).
3. Laravel garde ce token **dans sa session, côté serveur**. Le navigateur ne le voit jamais.
4. À chaque appel vers une route protégée de l'API, Laravel envoie le token dans le header `Authorization: Bearer <token>`.
5. Pour chaque requête, Spring vérifie la signature et la date du token, recharge l'utilisateur depuis la base, puis `SecurityConfig` décide si la requête est autorisée.

```
 Navigateur              Laravel (port 8000)                         Spring Boot (port 8080)              MySQL
 ──────────              ───────────────────                         ───────────────────────              ─────
 formulaire login ─────► AuthController::login
                           └─ POST /auth/login {email, password} ──► UserService.login
                                                                       ├─ AuthenticationManager ────────► SELECT user
                                                                       │    (compare le mot de passe avec BCrypt)
                                                                       └─ JwtService.generateToken
                         session : token + role  ◄────────────────── {token, role}
 cookie de session ◄──── redirection vers le catalogue


 clic « Réserver » ────► ReservationController::store
                           └─ $this->api()->post('/reservations') ─► JwtAuthenticationFilter
                              Authorization: Bearer <token>            ├─ vérifie signature + expiration
                                                                       ├─ recharge l'utilisateur ───────► SELECT user
                                                                       └─ SecurityConfig : autorisé ?
                                                                     ReservationController (Spring)
                                                                       └─ authentication.getName() = e-mail
```

Il y a donc **deux mécanismes différents** :

| Entre… | Mécanisme | Où c'est stocké |
|---|---|---|
| Navigateur ↔ Laravel | **session Laravel** (cookie de session classique) | table `sessions` de la base SQLite de Laravel |
| Laravel ↔ Spring | **token JWT** dans un header | nulle part côté Spring : l'API est *stateless* |

---

## 2. Carte des fichiers

### Backend (Spring Boot), dans `backend/pagestock/src/main/java/com/example/pagestock/`

| Fichier | Rôle |
|---|---|
| [config/SecurityConfig.java](backend/pagestock/src/main/java/com/example/pagestock/config/SecurityConfig.java) | **Le cœur.** Règles d'accès (public / connecté / admin), pas de session, CSRF désactivé, 401 si pas connecté, branche le filtre JWT. Fournit les beans `PasswordEncoder` et `AuthenticationManager`. |
| [security/JwtService.java](backend/pagestock/src/main/java/com/example/pagestock/security/JwtService.java) | Crée un token (au login) et le vérifie (à chaque requête). |
| [security/JwtAuthenticationFilter.java](backend/pagestock/src/main/java/com/example/pagestock/security/JwtAuthenticationFilter.java) | S'exécute avant chaque controller : lit le header `Authorization`, vérifie le token, dit à Spring qui est connecté. |
| [user/service/CustomUserDetailService.java](backend/pagestock/src/main/java/com/example/pagestock/user/service/CustomUserDetailService.java) | Charge un utilisateur depuis la base, à partir de son e-mail, dans le format attendu par Spring Security (`UserDetails`). |
| [user/service/UserService.java](backend/pagestock/src/main/java/com/example/pagestock/user/service/UserService.java) | `register` (crée le compte) et `login` (vérifie et crée le token). |
| [user/controller/AuthController.java](backend/pagestock/src/main/java/com/example/pagestock/user/controller/AuthController.java) | Endpoints `POST /auth/register` et `POST /auth/login`. |
| [user/dto/](backend/pagestock/src/main/java/com/example/pagestock/user/dto/) | `RegisterRequest`, `LoginRequest`, `LoginResponse`, `UserResponse`. |
| [user/model/User.java](backend/pagestock/src/main/java/com/example/pagestock/user/model/User.java), [Role.java](backend/pagestock/src/main/java/com/example/pagestock/user/model/Role.java) | L'entité utilisateur (table `users`) et l'enum des rôles. |
| [user/repository/UserRepository.java](backend/pagestock/src/main/java/com/example/pagestock/user/repository/UserRepository.java) | `findByEmail`, `existsByEmail`, `existsByPhoneNumber`. |
| [exceptions/](backend/pagestock/src/main/java/com/example/pagestock/exceptions/) | `EmailAlreadyExistsException` (409), `PhoneAlreadyExistsException` (409), `PasswordNotEqualsConfirmPasswordException` (400). |
| [config/DataSeeder.java](backend/pagestock/src/main/java/com/example/pagestock/config/DataSeeder.java) | Crée les comptes de test `user@gmail.com` et `admin@gmail.com` au démarrage. |
| `src/main/resources/application.properties` | `jwt.secret` et `jwt.expiration-ms`. |

### Frontend (Laravel), dans `frontend/pagestock/`

| Fichier | Rôle |
|---|---|
| [app/Http/Controllers/AuthController.php](frontend/pagestock/app/Http/Controllers/AuthController.php) | Affiche les formulaires, appelle `/auth/login` et `/auth/register`, met le token en session, déconnexion. |
| [app/Http/Controllers/Controller.php](frontend/pagestock/app/Http/Controllers/Controller.php) | `api()` : client HTTP qui ajoute automatiquement le token. |
| [app/Http/Middleware/EnsureApiToken.php](frontend/pagestock/app/Http/Middleware/EnsureApiToken.php) | Bloque les pages réservées aux utilisateurs connectés. |
| [app/Http/Middleware/EnsureAdmin.php](frontend/pagestock/app/Http/Middleware/EnsureAdmin.php) | Bloque les pages admin. |
| [bootstrap/app.php](frontend/pagestock/bootstrap/app.php) | Gestion centrale du 401 : déconnecte et renvoie vers `/login`. |
| [routes/web.php](frontend/pagestock/routes/web.php) | Quelles routes sont publiques, connectées ou admin. |
| [resources/views/auth/login.blade.php](frontend/pagestock/resources/views/auth/login.blade.php), [register.blade.php](frontend/pagestock/resources/views/auth/register.blade.php) | Les formulaires. |
| [resources/views/components/navigation.blade.php](frontend/pagestock/resources/views/components/navigation.blade.php) | Affiche « Inloggen » / « Uitloggen » / menu Admin selon la session. |

---

## 3. Les notions à comprendre d'abord

### 3.1 Authentification ≠ autorisation

| | Question | Si ça échoue |
|---|---|---|
| **Authentification** | « Qui es-tu ? » (login, token) | **401 Unauthorized** |
| **Autorisation** | « As-tu le droit de faire ça ? » (rôle) | **403 Forbidden** |

Le nom « 401 Unauthorized » est trompeur : il veut dire « non authentifié ». Le vrai « pas le droit », c'est le 403.

### 3.2 BCrypt : le hash du mot de passe

On ne stocke **jamais** le mot de passe, seulement son *hash* BCrypt. Dans la colonne `password` de la table `users`, ça ressemble à ceci :

```
$2a$10$Xq3n9...(22 caractères de sel)...(31 caractères de hash)
 │   │
 │   └─ coût = 10 : 2^10 tours de calcul (volontairement lent, pour freiner le brute-force)
 └─ version de BCrypt
```

- **À sens unique** : impossible de retrouver le mot de passe à partir du hash.
- **Avec sel (salt)** : un sel aléatoire est ajouté à chaque `encode(...)`, donc deux utilisateurs qui ont le même mot de passe n'ont pas le même hash. Le sel est stocké *dans* le hash lui-même.
- **Vérifier** = `passwordEncoder.matches(motDePasseTapé, hashEnBase)` : BCrypt relit le sel dans le hash, refait le calcul et compare. On ne « décode » jamais rien.

Dans le projet, on hashe à deux endroits : `UserService.register` et `DataSeeder.seedUser`. La comparaison, c'est Spring qui la fait au login (on ne l'écrit pas nous-mêmes).

### 3.3 JWT : le token

Un JWT (*JSON Web Token*) est une chaîne en trois parties séparées par des points :

```
eyJhbGciOiJIUzI1NiJ9 . eyJzdWIiOiJ1c2VyQGdtYWlsLmNvbSIsImlhdCI6MTc2MTU1NTYwMCwiZXhwIjoxNzYxNjQyMDAwfQ . 4f8Kx...
└──── header ───────┘   └──────────────────────────── payload ──────────────────────────────────────┘   └ signature ┘
```

Une fois décodé (par exemple sur jwt.io), ça donne :

```json
// header
{ "alg": "HS256" }

// payload (les "claims")
{
  "sub": "user@gmail.com",   // subject = l'e-mail de l'utilisateur
  "iat": 1761555600,         // issued at = date de création (en secondes)
  "exp": 1761642000          // expiration = création + 24 h
}

// signature
HMAC-SHA256( header + "." + payload , jwt.secret )
```

À retenir absolument :

- Le contenu est **lisible par tout le monde** : c'est du Base64, pas du chiffrement. On n'y met donc rien de secret.
- Le contenu est **impossible à modifier** : si quelqu'un remplace `user@gmail.com` par `admin@gmail.com`, la signature ne correspond plus, et seul le serveur peut recalculer une signature valide, puisqu'il est le seul à connaître `jwt.secret`.
- Chez nous, **le rôle n'est pas dans le token**. Il est relu en base à chaque requête (voir 8.2).

### 3.4 *Stateless* (sans état)

Spring ne garde **aucune** session : `SessionCreationPolicy.STATELESS`. Chaque requête doit apporter sa preuve (le token). Conséquences :

- redémarrer Spring ne déconnecte personne (le token reste valable tant que le secret ne change pas) ;
- n'importe quel client (Laravel, Postman, une future app mobile) peut utiliser l'API de la même façon ;
- en contrepartie, on ne peut pas « annuler » un token avant son expiration (voir 15).

### 3.5 La chaîne de filtres de Spring Security

Avant d'arriver au controller, chaque requête traverse une série de **filtres**. Chacun fait une chose, puis passe la main au suivant (*Chain of Responsibility*) :

```
requête HTTP
   │
   ▼
┌────────────────────────── chaîne de filtres de Spring Security ──────────────────────────┐
│  ...                                                                                     │
│  JwtAuthenticationFilter   ← LE NÔTRE : « qui est-ce ? » (lit le token)                  │
│  UsernamePasswordAuthenticationFilter (standard, inutilisé chez nous)                    │
│  ...                                                                                     │
│  ExceptionTranslationFilter ← transforme les erreurs de sécurité en 401 / 403            │
│  AuthorizationFilter        ← applique les règles de SecurityConfig : « a-t-il le droit ? » │
└──────────────────────────────────────────────────────────────────────────────────────────┘
   │
   ▼
DispatcherServlet → notre @RestController
```

### 3.6 Beans et injection de dépendances (IoC)

Une méthode annotée `@Bean` dans une classe `@Configuration` est appelée **une seule fois** par Spring au démarrage. Spring garde l'objet retourné et le donne à toute classe qui le demande dans son constructeur. Exemple : `UserService` demande un `PasswordEncoder`, et Spring lui passe le `BCryptPasswordEncoder` créé dans `SecurityConfig`. On ne fait jamais `new BCryptPasswordEncoder()` nous-mêmes ailleurs.

Les classes annotées `@Service` ou `@Component` (`JwtService`, `JwtAuthenticationFilter`, `CustomUserDetailService`) sont elles aussi créées et injectées par Spring.

### 3.7 `UserDetails`, *authorities* et le préfixe `ROLE_`

Spring Security ne connaît pas notre classe `User`. Il travaille avec son propre format, `UserDetails`, qui contient trois choses : un *username* (chez nous, l'e-mail), un mot de passe (le hash) et des *authorities* (les droits).

`.roles("ADMIN")` crée l'authority **`ROLE_ADMIN`**, et `hasRole("ADMIN")` cherche justement **`ROLE_ADMIN`**. Le préfixe `ROLE_` est ajouté et retiré automatiquement, sauf quand on lit les authorities à la main (comme dans `UserService.login` ou `ReviewController.delete`).

### 3.8 `SecurityContextHolder` : la mémoire de la requête en cours

C'est l'endroit où Spring range « qui est connecté » **pendant la durée d'une requête**. Le filtre JWT le remplit, les règles d'accès le lisent, et le paramètre `Authentication authentication` d'un controller vient de là. À la fin de la requête, il est vidé.

---

## 4. Configuration

### 4.1 Dépendances ([pom.xml](backend/pagestock/pom.xml))

```xml
<dependency>  <!-- Spring Security : filtres, AuthenticationManager, BCrypt... -->
    <groupId>org.springframework.boot</groupId>
    <artifactId>spring-boot-starter-security</artifactId>
</dependency>

<!-- jjwt : bibliothèque pour créer/lire les JWT, en 3 morceaux -->
<dependency>
    <groupId>io.jsonwebtoken</groupId>
    <artifactId>jjwt-api</artifactId>       <!-- les classes qu'on utilise dans le code (Jwts, Keys...) -->
    <version>0.12.6</version>
</dependency>
<dependency>
    <groupId>io.jsonwebtoken</groupId>
    <artifactId>jjwt-impl</artifactId>      <!-- l'implémentation, seulement à l'exécution -->
    <version>0.12.6</version>
    <scope>runtime</scope>
</dependency>
<dependency>
    <groupId>io.jsonwebtoken</groupId>
    <artifactId>jjwt-jackson</artifactId>   <!-- lit/écrit le JSON du token avec Jackson -->
    <version>0.12.6</version>
    <scope>runtime</scope>
</dependency>
```

> Dès qu'on ajoute `spring-boot-starter-security`, **toutes** les routes deviennent protégées par défaut. C'est `SecurityConfig` qui rouvre ce qui doit être public.

### 4.2 `application.properties` (backend)

```properties
spring.web.error.include-message=always          # le JSON d'erreur contient "message" (lu par Laravel pour les 409)
spring.web.error.include-binding-errors=always   # le JSON d'erreur contient les erreurs de validation par champ

jwt.secret=CHANGE_ME_MIN_32_CHARACTERS           # clé secrète de signature, AU MOINS 32 caractères
jwt.expiration-ms=86400000                       # durée de vie du token : 86 400 000 ms = 24 h
```

- `application.properties` n'est pas dans git (il contient le mot de passe MySQL et le secret). Le dépôt contient `application.properties.example`.
- Si `jwt.secret` fait moins de 32 caractères (256 bits), l'application **refuse de démarrer** (`WeakKeyException` de jjwt).
- jjwt choisit l'algorithme selon la longueur de la clé : de 32 à 47 octets, HS256 ; à partir de 48, HS384 ; à partir de 64, HS512. Ça ne change rien au fonctionnement.

### 4.3 Laravel (`.env` et `config/services.php`)

```dotenv
API_URL=http://localhost:8080     # adresse de l'API Spring
SESSION_DRIVER=database           # sessions dans la table "sessions" (SQLite)
SESSION_LIFETIME=120              # minutes d'inactivité avant que la session expire
```

```php
// config/services.php
'backend' => [
    'url' => env('API_URL'),
],
```

Partout dans le code, l'adresse de l'API est récupérée avec `config('services.backend.url')`.

---

## 5. Le modèle : `User` et `Role`

### 5.1 L'entité [`User`](backend/pagestock/src/main/java/com/example/pagestock/user/model/User.java)

```java
@Entity
@Table(name = "users")              // (1)
public class User {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @NotBlank @Size(max = 50) private String firstName;
    @NotBlank @Size(max = 50) private String lastName;

    @NotBlank
    @Column(unique = true, nullable = false)   // (2)
    @Email
    private String email;

    @NotBlank
    private String password;                   // (3)

    @NotBlank
    @Column(unique = true, nullable = false)
    private String phoneNumber;

    @Enumerated(EnumType.STRING)               // (4)
    @Column(nullable = false)
    private Role role = Role.USER;             // (5)
    // ... constructeurs, getters, setters
}
```

1. La table s'appelle `users` et pas `user`, parce que `user` est un mot réservé dans plusieurs bases de données.
2. L'e-mail est unique **en base**, et sert d'identifiant de connexion. Il est toujours stocké en minuscules (voir `register`).
3. Ce champ contient le **hash BCrypt**, jamais le mot de passe en clair.
4. Le rôle est stocké en texte (`"USER"`, `"ADMIN"`) et non en nombre (0, 1). Si on réordonne l'enum, les données restent correctes.
5. Par défaut, tout nouvel utilisateur est `USER`.

### 5.2 L'enum [`Role`](backend/pagestock/src/main/java/com/example/pagestock/user/model/Role.java)

```java
public enum Role {
    USER,    // client : réserver, annuler ses réservations, écrire des reviews
    ADMIN    // gère le catalogue, voit toutes les réservations, confirme les retraits
}
```

### 5.3 [`UserRepository`](backend/pagestock/src/main/java/com/example/pagestock/user/repository/UserRepository.java)

```java
public interface UserRepository extends ListCrudRepository<User, Long> {
    Optional<User> findByEmail(String email);        // login + filtre JWT
    boolean existsByEmail(String email);              // inscription + DataSeeder
    boolean existsByPhoneNumber(String phoneNumber);  // inscription
}
```

Spring Data génère les requêtes SQL à partir du nom des méthodes (`findByEmail` donne `SELECT ... WHERE email = ?`). La comparaison est **exacte**, c'est pourquoi on passe toujours l'e-mail déjà nettoyé (`trim().toLowerCase()`).

---

## 6. Inscription

### 6.1 Vue d'ensemble

```
Navigateur ── POST /register (formulaire) ──► Laravel AuthController::register
                                                ├─ $request->validate(...)            → erreurs sous les champs
                                                └─ Http::post(API/auth/register)
                                                       │
                                                       ▼
                                              Spring AuthController.register
                                                ├─ @Valid RegisterRequest             → 400
                                                └─ UserService.register
                                                     ├─ password ≠ confirmPassword    → 400
                                                     ├─ e-mail déjà utilisé           → 409
                                                     ├─ téléphone déjà utilisé        → 409
                                                     ├─ hash BCrypt du mot de passe
                                                     └─ save (rôle USER)              → 201 + UserResponse
                                                       │
Laravel ◄──────────────────────────────────────────────┘
  ├─ 409    → retour au formulaire avec le message de Spring
  ├─ autre erreur → retour au formulaire avec un message
  └─ 201    → redirection vers /login, « Account aangemaakt, je kan nu inloggen. »
```

L'inscription **ne connecte pas** l'utilisateur : il doit ensuite passer par le login.

### 6.2 Laravel : [`AuthController::register`](frontend/pagestock/app/Http/Controllers/AuthController.php)

```php
public function register(Request $request)
{
    $data = $request->validate([                         // (1)
        'firstName' => 'required|max:50',
        'lastName' => 'required|max:50',
        'email' => 'required|email',
        'password' => 'required|min:8',
        'confirmPassword' => 'required|same:password',
        'phoneNumber' => 'required',
    ]);

    $response = Http::post(config('services.backend.url') . '/auth/register', $data);   // (2)

    if ($response->status() === 409) {                   // (3)
        return back()
            ->withErrors(['error' => $response->json('message') ?? "Dit email of telefoonnummer is al in gebruik."])
            ->withInput($request->except('password', 'confirmPassword'));                 // (4)
    }

    if ($response->failed()) {                           // (5)
        return back()
            ->withErrors(['error' => $response->json('message') ?? 'Registratie mislukt, controleer je gegevens.'])
            ->withInput($request->except('password', 'confirmPassword'));
    }

    return redirect()->route('login')->with('success', 'Account aangemaakt, je kan nu inloggen.');  // (6)
}
```

1. **Première validation, côté Laravel.** Mêmes règles que dans Spring. Si ça échoue, Laravel renvoie automatiquement au formulaire avec les erreurs (affichées par `@error('champ')` sous chaque champ) : l'API n'est même pas appelée.
2. Appel **sans token** (`Http::post` direct, pas `$this->api()`) : la route est publique, l'utilisateur n'a pas encore de token. Les clés du tableau (`firstName`, `confirmPassword`…) deviennent les clés JSON, elles doivent donc correspondre **exactement** aux noms des champs du `RegisterRequest` Java.
3. 409 = e-mail ou téléphone déjà utilisé. On affiche le message de Spring (`"That email is already registered"` ou `"A user with the same phone number already exists."`).
4. On remet les champs remplis dans le formulaire (`old('email')`…), **sauf les mots de passe** : on ne renvoie jamais un mot de passe au navigateur.
5. Toute autre erreur (400 par exemple). En pratique, c'est rare, puisque Laravel a déjà validé les mêmes règles.
6. Succès : redirection vers la page de login avec un message vert.

### 6.3 Spring : le DTO [`RegisterRequest`](backend/pagestock/src/main/java/com/example/pagestock/user/dto/RegisterRequest.java)

```java
public record RegisterRequest(
        @NotBlank(message = "First name can not be empty.") @Size(max = 50) String firstName,
        @NotBlank(message = "Last name can not be empty.")  @Size(max = 50) String lastName,
        @NotBlank(message = "Email name can not be empty.") @Email(message = "Email is not valid") String email,
        @NotBlank(message = "Password can not be empty.") @Size(min = 8) String password,
        @NotBlank(message = "Password can not be empty.") @Size(min = 8) String confirmPassword,
        @NotBlank(message = "Phone number can not be empty.") String phoneNumber) {
}
```

C'est la **deuxième validation**, côté API, déclenchée par `@Valid` dans le controller. Elle est nécessaire même si Laravel valide déjà, parce que l'API peut être appelée par autre chose que Laravel (Postman, par exemple). On ne fait jamais confiance au client.

### 6.4 Spring : [`AuthController.register`](backend/pagestock/src/main/java/com/example/pagestock/user/controller/AuthController.java)

```java
@RestController
@RequestMapping("/auth")
public class AuthController {

    @PostMapping("/register")
    public ResponseEntity<UserResponse> register(@Valid @RequestBody RegisterRequest registerRequest) {
        return ResponseEntity.status(HttpStatus.CREATED).body(userService.register(registerRequest));
    }
}
```

`@RequestBody` transforme le JSON en `RegisterRequest`, et `@Valid` vérifie les annotations. En cas d'échec, on obtient un 400 avant même d'entrer dans la méthode. Le code de retour est 201 Created, puisqu'une ressource a été créée.

### 6.5 Spring : [`UserService.register`](backend/pagestock/src/main/java/com/example/pagestock/user/service/UserService.java)

```java
public UserResponse register(RegisterRequest registerRequest) {

    if (!registerRequest.password().equals(registerRequest.confirmPassword())) {      // (1)
        throw new PasswordNotEqualsConfirmPasswordException();                         //     → 400
    }

    String cleanEmail = registerRequest.email().trim().toLowerCase();                  // (2)

    if (userRepository.existsByEmail(cleanEmail)) {                                    // (3)
        throw new EmailAlreadyExistsException();                                       //     → 409
    }

    if (userRepository.existsByPhoneNumber(registerRequest.phoneNumber())) {
        throw new PhoneAlreadyExistsException("A user with the same phone number already exists.");  // → 409
    }

    String encodedPassword = passwordEncoder.encode(registerRequest.password());       // (4)

    User user = new User();
    user.setFirstName(registerRequest.firstName().trim());
    user.setLastName(registerRequest.lastName().trim());
    user.setEmail(cleanEmail);
    user.setPassword(encodedPassword);
    user.setPhoneNumber(registerRequest.phoneNumber().trim());
                                                                                       // (5)
    return toResponse(userRepository.save(user));                                      // (6)
}
```

1. On compare `password` avec `confirmPassword`.
2. L'e-mail est normalisé : `" Test@Mail.com "` devient `"test@mail.com"`. Sans ça, ce seraient deux comptes différents. Le login fait exactement la même normalisation.
3. On vérifie l'unicité **avant** de sauvegarder, pour renvoyer un 409 clair. Sans ces vérifications, c'est la contrainte `unique` de la base qui refuserait, avec une erreur 500 illisible.
4. Le mot de passe est hashé avec le bean `PasswordEncoder` (BCrypt), injecté par Spring.
5. Aucun `setRole(...)` : le rôle reste `USER` (valeur par défaut dans l'entité). **Impossible de devenir admin par l'inscription**, même en ajoutant `"role": "ADMIN"` dans le JSON, puisque `RegisterRequest` n'a pas ce champ.
6. On renvoie un `UserResponse`, **sans** le mot de passe ni le hash.

Les exceptions définissent elles-mêmes leur code HTTP grâce à `@ResponseStatus` :

```java
@ResponseStatus(HttpStatus.CONFLICT)   // → 409
public class EmailAlreadyExistsException extends RuntimeException {
    public EmailAlreadyExistsException() {
        super("That email is already registered");
    }
}
```

---

## 7. Connexion

### 7.1 Vue d'ensemble

```
Navigateur ── POST /login {email, password} ──► Laravel AuthController::login
                                                  ├─ validate (required, email)
                                                  └─ Http::post(API/auth/login)
                                                         │
                                                         ▼
                                                Spring AuthController.login
                                                  └─ UserService.login
                                                       ├─ authenticationManager.authenticate(email, password)
                                                       │     ├─ CustomUserDetailService.loadUserByUsername(email)  → SELECT
                                                       │     └─ BCrypt : matches(password, hash) ?
                                                       │           ├─ non → BadCredentialsException → 401
                                                       │           └─ oui ↓
                                                       ├─ rôle : "ROLE_ADMIN" → "ADMIN"
                                                       └─ jwtService.generateToken(userDetails)
                                                         │
                                                         ▼  200 {"token": "eyJ...", "role": "ADMIN"}
Laravel
  ├─ erreur  → retour au formulaire : « E-mailadres of wachtwoord is fout. »
  └─ succès  → session(['token' => ..., 'role' => ...])
               session()->regenerate()
               redirection vers le catalogue
```

### 7.2 Laravel : [`AuthController::login`](frontend/pagestock/app/Http/Controllers/AuthController.php)

```php
public function login(Request $request)
{
    $credentials = $request->validate([                                          // (1)
        'email' => 'required|email',
        'password' => 'required',
    ]);

    $response = Http::post(config('services.backend.url') . '/auth/login', $credentials);   // (2)

    if ($response->failed()) {                                                   // (3)
        return back()
            ->withErrors(['email' => 'E-mailadres of wachtwoord is fout.'])
            ->onlyInput('email');                                                // (4)
    }

    session(['token' => $response->json('token'), 'role' => $response->json('role')]);   // (5)

    $request->session()->regenerate();                                           // (6)

    return redirect()->route('catalog.index');
}
```

1. Validation minimale : les deux champs sont remplis et l'e-mail a un format valide. Pas de `min:8` ici, volontairement (voir 7.3).
2. Appel sans token : la route `/auth/login` est publique.
3. **N'importe quelle** erreur (401 mauvais identifiants, 400…) donne **le même** message. On ne dit jamais si c'est l'e-mail ou le mot de passe qui est faux.
4. On remet l'e-mail dans le champ, mais pas le mot de passe.
5. **Le moment clé côté Laravel** : le token et le rôle sont rangés dans la session. À partir de là, l'utilisateur est considéré comme « connecté » par Laravel.
6. `regenerate()` change l'identifiant de session (le cookie) tout en gardant son contenu. Cela protège contre la **session fixation** : si un attaquant avait réussi à faire utiliser à la victime un identifiant de session qu'il connaît, cet identifiant ne sert plus à rien après le login.

### 7.3 Spring : les DTO du login

```java
public record LoginRequest(
        @NotBlank(message = "You must fill the email field to connect.")    String email,
        @NotBlank(message = "You must fill the password field to connect.") String password
) {}

public record LoginResponse(String token, String role) {}
```

- Pas de `@Size(min = 8)` sur le login : si un jour on change la règle de longueur, les anciens comptes doivent pouvoir continuer à se connecter. La seule vraie vérification, c'est la comparaison BCrypt.
- `role` est renvoyé **sans** préfixe (`"ADMIN"`, pas `"ROLE_ADMIN"`), pour que Laravel sache quels menus afficher.

```java
@PostMapping("/login")
public ResponseEntity<LoginResponse> login(@Valid @RequestBody LoginRequest loginRequest) {
    return ResponseEntity.ok(userService.login(loginRequest));
}
```

### 7.4 Spring : [`UserService.login`](backend/pagestock/src/main/java/com/example/pagestock/user/service/UserService.java)

```java
public LoginResponse login(LoginRequest loginRequest) {
    Authentication authentication = authenticationManager.authenticate(        // (1)
            new UsernamePasswordAuthenticationToken(                             // (2)
                    loginRequest.email().trim().toLowerCase(),                   // (3)
                    loginRequest.password()));

    UserDetails userDetails = (UserDetails) authentication.getPrincipal();       // (4)

    String role = userDetails.getAuthorities().iterator().next()                 // (5)
            .getAuthority().replace("ROLE_", "");

    return new LoginResponse(jwtService.generateToken(userDetails), role);       // (6)
}
```

1. **On ne vérifie pas le mot de passe nous-mêmes** : on demande à l'`AuthenticationManager` de Spring. S'il échoue, il lève une `BadCredentialsException` et la méthode s'arrête là.
2. `UsernamePasswordAuthenticationToken` est un objet Spring qui veut dire « voici un e-mail et un mot de passe à vérifier ». **Ce n'est pas le JWT**, malgré le mot « token » dans le nom.
3. Même normalisation de l'e-mail qu'à l'inscription.
4. En cas de succès, le *principal* (« qui est connecté ») est le `UserDetails` créé par `CustomUserDetailService`.
5. On lit la première (et unique) authority, `"ROLE_ADMIN"`, et on retire le préfixe pour obtenir `"ADMIN"`.
6. On crée le JWT et on renvoie `{token, role}`.

### 7.5 Ce qui se passe à l'intérieur de `authenticate(...)`

On ne voit pas ce code, puisqu'il appartient à Spring, mais c'est utile de savoir l'expliquer :

```
authenticationManager.authenticate( {email, password} )
   │
   ▼
ProviderManager                   (l'AuthenticationManager que Spring a construit tout seul)
   │
   ▼
DaoAuthenticationProvider         (créé automatiquement, parce que le projet contient
   │                               un bean UserDetailsService ET un bean PasswordEncoder)
   ├─ 1. customUserDetailService.loadUserByUsername(email)
   │        └─ introuvable → UsernameNotFoundException
   │                         ...que Spring transforme en BadCredentialsException (voir 15)
   ├─ 2. passwordEncoder.matches(motDePasseTapé, hashEnBase)
   │        └─ false → BadCredentialsException
   └─ 3. OK → renvoie un Authentication "authentifié", dont le principal est le UserDetails
```

**Comment une `BadCredentialsException` devient un 401 ?** L'exception remonte hors du controller. Le filtre `ExceptionTranslationFilter` (voir 3.5), qui « entoure » le reste de la chaîne, voit passer une exception d'authentification et appelle l'*entry point* configuré dans `SecurityConfig` : `HttpStatusEntryPoint(HttpStatus.UNAUTHORIZED)`. Résultat : une réponse 401, sans corps.

### 7.6 Spring : [`CustomUserDetailService`](backend/pagestock/src/main/java/com/example/pagestock/user/service/CustomUserDetailService.java)

```java
@Service
public class CustomUserDetailService implements UserDetailsService {                // (1)

    private final UserRepository userRepository;

    @Override
    public UserDetails loadUserByUsername(String email) throws UsernameNotFoundException {
        User user = userRepository.findByEmail(email.trim().toLowerCase())          // (2)
                .orElseThrow(() -> new UsernameNotFoundException("User not found: " + email));

        return org.springframework.security.core.userdetails.User                   // (3)
                .withUsername(user.getEmail())
                .password(user.getPassword())                                       // (4)
                .roles(user.getRole().name())                                       // (5)
                .build();
    }
}
```

1. `UserDetailsService` est une interface de Spring Security qui ne contient qu'une méthode : « donne-moi l'utilisateur qui porte ce nom ». On l'implémente pour dire à Spring où trouver nos utilisateurs (dans MySQL, via le repository, par e-mail). Spring s'appuie sur ce bean à **deux** endroits : au login (7.5) et dans le filtre JWT (8.2).
2. Le « username » de Spring correspond à notre e-mail.
3. Le nom complet `org.springframework...User` est obligatoire, parce que notre entité s'appelle aussi `User`. Deux classes du même nom dans deux packages différents : il faut préciser laquelle.
4. On passe le **hash** : c'est Spring qui le comparera au mot de passe tapé.
5. `.roles("ADMIN")` donne l'authority `ROLE_ADMIN` (voir 3.7).

### 7.7 Spring : les beans dans [`SecurityConfig`](backend/pagestock/src/main/java/com/example/pagestock/config/SecurityConfig.java)

```java
@Bean
public PasswordEncoder passwordEncoder() {
    return new BCryptPasswordEncoder();          // coût par défaut : 10
}

@Bean
public AuthenticationManager authenticationManager(AuthenticationConfiguration config) throws Exception {
    return config.getAuthenticationManager();
}
```

- `passwordEncoder()` : l'outil de hashage, partagé par `UserService`, `DataSeeder` et le `DaoAuthenticationProvider`.
- `authenticationManager(...)` : Spring construit lui-même l'`AuthenticationManager` avec notre `UserDetailsService` et notre `PasswordEncoder`. Cette méthode se contente de l'**exposer comme bean**, pour qu'on puisse l'injecter dans `UserService`. Sans elle, `UserService` ne pourrait pas le recevoir dans son constructeur.

### 7.8 Spring : la création du token dans [`JwtService`](backend/pagestock/src/main/java/com/example/pagestock/security/JwtService.java)

```java
@Service
public class JwtService {

    private final SecretKey key;
    private final long expirationMs;

    @Autowired
    public JwtService(@Value("${jwt.secret}") String secret,                         // (1)
                      @Value("${jwt.expiration-ms}") long expirationMs) {
        this.key = Keys.hmacShaKeyFor(secret.getBytes(StandardCharsets.UTF_8));     // (2)
        this.expirationMs = expirationMs;
    }

    public String generateToken(UserDetails userDetails) {
        Date now = new Date();
        return Jwts.builder()
                .subject(userDetails.getUsername())                                  // (3)
                .issuedAt(now)                                                       // (4)
                .expiration(new Date(now.getTime() + expirationMs))                  // (5)
                .signWith(key)                                                       // (6)
                .compact();                                                          // (7)
    }
    // ...
}
```

1. `@Value("${...}")` lit les valeurs de `application.properties`.
2. Le texte du secret est transformé en clé cryptographique HMAC. Cette ligne lève une exception si le secret est trop court.
3. `sub` (subject) = l'e-mail. C'est **la seule** information sur l'utilisateur contenue dans le token.
4. `iat` = date de création.
5. `exp` = maintenant + 24 h. Passé cette date, le token est refusé.
6. La signature, calculée à partir du contenu et de la clé secrète.
7. Assemble le tout en `header.payload.signature`.

---

## 8. Une requête protégée (après la connexion)

### 8.1 Laravel envoie le token : [`Controller::api()`](frontend/pagestock/app/Http/Controllers/Controller.php)

```php
abstract class Controller
{
    public function api()
    {
        return Http::withToken(session('token'))                          // (1)
            ->baseUrl(config('services.backend.url'))                     // (2)
            ->throwIf(fn ($response) => $response->status() === 401);    // (3)
    }
}
```

1. `withToken(...)` ajoute le header `Authorization: Bearer <token de la session>`.
2. On peut ensuite écrire `$this->api()->get('/reservations/me')` sans répéter l'URL.
3. Si l'API répond 401 (token expiré ou invalide), une exception est levée. Elle est attrapée **une seule fois**, de façon centrale, dans `bootstrap/app.php` (voir 9.5).

Tous les controllers héritent de cette classe. Exemple dans `ReservationController` :

```php
$response = $this->api()->post('/reservations', ['lines' => $lines]);
```

> Les pages publiques (catalogue, détail d'un livre) utilisent `Http::get(...)` directement, sans token, parce que ces routes sont publiques dans Spring.

### 8.2 Spring lit le token : [`JwtAuthenticationFilter`](backend/pagestock/src/main/java/com/example/pagestock/security/JwtAuthenticationFilter.java)

```java
@Component
public class JwtAuthenticationFilter extends OncePerRequestFilter {                       // (1)

    private final JwtService jwtService;
    private final UserDetailsService userDetailsService;

    @Override
    protected void doFilterInternal(HttpServletRequest request,
                                    HttpServletResponse response,
                                    FilterChain filterChain) throws ServletException, IOException {

        String header = request.getHeader("Authorization");

        if (header == null || !header.startsWith("Bearer ")) {                            // (2)
            filterChain.doFilter(request, response);
            return;
        }

        String token = header.substring(7);                                               // (3)

        try {
            String email = jwtService.extractEmail(token);                                // (4)

            if (SecurityContextHolder.getContext().getAuthentication() == null) {         // (5)
                UserDetails userDetails = userDetailsService.loadUserByUsername(email);   // (6)

                if (jwtService.isTokenValid(token, userDetails)) {                        // (7)
                    UsernamePasswordAuthenticationToken authentication =
                            new UsernamePasswordAuthenticationToken(
                                    userDetails, null, userDetails.getAuthorities());     // (8)
                    authentication.setDetails(new WebAuthenticationDetailsSource().buildDetails(request));

                    SecurityContextHolder.getContext().setAuthentication(authentication); // (9)
                }
            }
        } catch (JwtException | UsernameNotFoundException e) {                            // (10)
        }

        filterChain.doFilter(request, response);                                          // (11)
    }
}
```

1. `OncePerRequestFilter` garantit que le filtre ne s'exécute qu'**une fois** par requête. `@Component` permet à Spring de le créer et de l'injecter dans `SecurityConfig`.
2. Pas de header, ou un header qui ne commence pas par `Bearer ` : on ne fait **rien**, la requête continue en tant qu'anonyme. Ce n'est pas le filtre qui décide si c'est permis, mais les règles de `SecurityConfig` (étape suivante).
3. `"Bearer "` fait 7 caractères. On garde ce qui suit, c'est-à-dire le token.
4. `extractEmail` vérifie **d'abord** la signature et la date d'expiration (voir 8.3), puis lit le `sub`. Si le token est falsifié ou expiré, une `JwtException` est levée et on saute directement au point (10).
5. On ne fait le travail que si personne n'est encore authentifié pour cette requête.
6. **On recharge l'utilisateur depuis la base, à chaque requête.** C'est un choix :
   - si un admin change le rôle de quelqu'un, la modification s'applique dès la requête suivante ;
   - un utilisateur supprimé ne peut plus entrer (`UsernameNotFoundException`) ;
   - c'est d'ici que vient le rôle, puisqu'il n'est pas dans le token ;
   - le prix à payer : un `SELECT` en plus par requête protégée.
7. Deuxième vérification : le token appartient bien à cet utilisateur et n'a pas expiré.
8. On crée un objet « utilisateur authentifié » pour Spring : **qui** (`userDetails`), **mot de passe** (`null`, le token sert de preuve), **droits** (`ROLE_USER` ou `ROLE_ADMIN`). Le constructeur à 3 arguments marque l'objet comme authentifié.
9. **Le moment clé côté Spring** : à partir d'ici, et jusqu'à la fin de la requête, Spring sait qui est connecté.
10. Token falsifié, expiré ou mal formé, ou utilisateur supprimé : on **avale** l'erreur. La requête reste anonyme et, si la route est protégée, Spring répondra 401. Le filtre ne refuse jamais une requête lui-même.
11. On passe **toujours** la main au filtre suivant.

> Conséquence intéressante : un token invalide envoyé sur une route **publique** (`GET /books`) ne bloque rien. La requête passe en anonyme.

### 8.3 Spring vérifie le token : [`JwtService`](backend/pagestock/src/main/java/com/example/pagestock/security/JwtService.java) (suite)

```java
public String extractEmail(String token) {
    return parseClaims(token).getSubject();
}

public boolean isTokenValid(String token, UserDetails userDetails) {
    Claims claims = parseClaims(token);
    return claims.getSubject().equals(userDetails.getUsername())
            && claims.getExpiration().after(new Date());
}

private Claims parseClaims(String token) {
    return Jwts.parser()
            .verifyWith(key)              // la clé qui doit avoir produit la signature
            .build()
            .parseSignedClaims(token)     // recalcule la signature, compare, vérifie "exp" ; sinon → JwtException
            .getPayload();                // le contenu (sub, iat, exp)
}
```

`parseSignedClaims` fait tout le travail de sécurité : il recalcule la signature avec **notre** clé et la compare à celle du token. Si elles diffèrent (token modifié ou signé avec une autre clé), ou si `exp` est dépassé, il lève une exception. On ne lit **jamais** le contenu d'un token sans l'avoir vérifié.

### 8.4 Spring décide : [`SecurityConfig.securityFilterChain`](backend/pagestock/src/main/java/com/example/pagestock/config/SecurityConfig.java)

```java
@Bean
public SecurityFilterChain securityFilterChain(HttpSecurity http,
                                               JwtAuthenticationFilter jwtAuthenticationFilter) throws Exception {
    http
            .csrf(csrf -> csrf.disable())                                                         // (1)
            .sessionManagement(session ->
                    session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))               // (2)

            .authorizeHttpRequests(auth -> auth                                                   // (3)
                    .requestMatchers("/auth/**", "/error").permitAll()                            // règle 1
                    .requestMatchers(HttpMethod.GET, "/books/**", "/authors/**", "/categories/**").permitAll()   // règle 2
                    .requestMatchers(HttpMethod.POST, "/books/*/reviews").authenticated()         // règle 3
                    .requestMatchers(HttpMethod.DELETE, "/books/reviews/*").authenticated()       // règle 4
                    .requestMatchers("/books/**", "/authors/**", "/categories/**", "/reservations/*/pickup").hasRole("ADMIN")  // règle 5
                    .requestMatchers(HttpMethod.GET, "/reservations").hasRole("ADMIN")            // règle 6
                    .anyRequest().authenticated())                                                // règle 7

            .exceptionHandling(exceptions ->
                    exceptions.authenticationEntryPoint(new HttpStatusEntryPoint(HttpStatus.UNAUTHORIZED)))   // (4)

            .addFilterBefore(jwtAuthenticationFilter, UsernamePasswordAuthenticationFilter.class);           // (5)

    return http.build();
}
```

1. **CSRF désactivé**, parce qu'une attaque CSRF exploite les cookies que le navigateur envoie automatiquement. L'API n'utilise pas de cookie : le token est mis *explicitement* dans un header, donc l'attaque ne fonctionne pas. (Laravel, qui utilise des cookies, garde sa protection CSRF, voir 9.6.)
2. **Aucune session** côté Spring (*stateless*).
3. **Les règles d'accès. L'ordre compte : la première règle qui correspond l'emporte.** On met donc les règles précises avant les règles générales.
   - `*` = exactement un segment d'URL (`/books/*/reviews` correspond à `/books/9780451524935/reviews`).
   - `**` = n'importe quel nombre de segments (`/books/**` correspond à `/books`, `/books/123`, `/books/123/reviews`…).
   - `permitAll()` = public ; `authenticated()` = n'importe quel utilisateur connecté ; `hasRole("ADMIN")` = authority `ROLE_ADMIN`.
   - `/error` doit être public : quand une erreur survient (un 400 de validation, par exemple), Spring Boot redirige en interne vers `/error` pour construire le JSON d'erreur. Si `/error` était protégé, un utilisateur anonyme recevrait un 401 à la place du vrai 400. C'est exactement le bug qu'on a eu pendant le développement (voir `docs/journal-auth.md`).
4. Sans cette ligne, Spring renverrait 403 à un utilisateur **non connecté**. On veut 401 (« qui es-tu ? »), et garder 403 pour « je sais qui tu es, mais tu n'as pas le droit ».
5. On branche notre filtre JWT **avant** le filtre standard de Spring, pour que l'utilisateur soit déjà connu au moment où les règles sont vérifiées.

> La méthode reçoit `JwtAuthenticationFilter` en paramètre : c'est encore de l'injection de dépendances. Spring passe le `@Component` qu'il a créé.

### 8.5 Exemples : quelle règle s'applique ?

| Requête | Règle | Sans token | Token `USER` | Token `ADMIN` |
|---|---|---|---|---|
| `POST /auth/login` | 1 | ✅ | ✅ | ✅ |
| `GET /books`, `GET /books/{isbn}` | 2 | ✅ | ✅ | ✅ |
| `GET /books/{isbn}/reviews` | 2 | ✅ | ✅ | ✅ |
| `POST /books/{isbn}/reviews` | 3 | 401 | ✅ | ✅ |
| `DELETE /books/reviews/{id}` | 4 | 401 | ✅ *(sa propre review, sinon 403 du service)* | ✅ |
| `POST /books`, `PUT /authors/{id}`, `DELETE /categories/{id}` | 5 | 401 | **403** | ✅ |
| `PATCH /reservations/{id}/pickup` | 5 | 401 | **403** | ✅ |
| `GET /reservations` (toutes) | 6 | 401 | **403** | ✅ |
| `GET /reservations/me` | 7 | 401 | ✅ | ✅ |
| `POST /reservations` | 7 | 401 | ✅ | ✅ |
| `PATCH /reservations/{id}/cancel` | 7 | 401 | ✅ *(la sienne, vérifié par le service)* | ✅ |

`GET /reservations/me` n'est **pas** touché par la règle 6 : `"/reservations"` (sans `*`) ne correspond qu'à l'URL exacte `/reservations`.

Deux niveaux de contrôle, à bien distinguer :

- **`SecurityConfig`** décide selon l'URL et le rôle (« les USER peuvent-ils supprimer des reviews ? »).
- **Le service** décide selon les données (« est-ce que *cette* review est la sienne ? »). Par exemple, `ReviewService.deleteReview` vérifie que l'utilisateur est l'auteur de la review ou un admin.

### 8.6 Utiliser l'utilisateur connecté dans un controller

Il suffit d'ajouter un paramètre `Authentication`. Spring le remplit avec ce que le filtre JWT a mis dans le `SecurityContextHolder` :

```java
// ReservationController
@PostMapping
public ResponseEntity<ReservationResponse> create(Authentication authentication,
                                                  @Valid @RequestBody CreateReservationRequest request) {
    String emailUser = authentication.getName();           // = le "sub" du token = l'e-mail
    return ResponseEntity.status(HttpStatus.CREATED).body(reservationService.create(emailUser, request));
}
```

**L'utilisateur vient du token, jamais du body.** Un utilisateur ne peut donc pas créer une réservation au nom de quelqu'un d'autre en modifiant le JSON.

Pour connaître le rôle dans un controller :

```java
// ReviewController.delete
boolean isAdmin = authentication.getAuthorities().stream()
        .anyMatch(a -> a.getAuthority().equals("ROLE_ADMIN"));   // ici, il faut écrire le préfixe ROLE_ soi-même
reviewService.deleteReview(id, authentication.getName(), isAdmin);
```

---

## 9. Côté Laravel : protéger les pages

### 9.1 Les groupes de routes ([routes/web.php](frontend/pagestock/routes/web.php))

```php
// Publiques
Route::get('/', [CatalogController::class, 'index'])->name('catalog.index');
Route::get('/login', [AuthController::class, 'showLogin'])->name('login');
Route::post('/login', [AuthController::class, 'login']);
Route::get('/register', [AuthController::class, 'showRegister'])->name('register');
Route::post('/register', [AuthController::class, 'register']);
Route::post('/logout', [AuthController::class, 'logout'])->name('logout');

// Connecté
Route::middleware(EnsureApiToken::class)->group(function () {
    Route::get('/cart', ...);
    Route::get('/reservations', ...);
    // ...

    // Connecté ET admin
    Route::middleware(EnsureAdmin::class)->prefix('admin')->group(function () {
        Route::get('/books', ...);
        // ...
    });
});
```

Les middlewares s'exécutent **avant** le controller, dans l'ordre : d'abord `EnsureApiToken`, puis `EnsureAdmin`. C'est le même principe que la chaîne de filtres de Spring.

### 9.2 [`EnsureApiToken`](frontend/pagestock/app/Http/Middleware/EnsureApiToken.php) : « est-il connecté ? »

```php
public function handle(Request $request, Closure $next): Response
{
    if (!session()->has('token')) {
        return redirect()->route('login')->with('error', 'U bent niet ingelogd. Log in of register.');
    }
    return $next($request);
}
```

Pour Laravel, « connecté » veut simplement dire « il y a un token dans la session ». La **validité** du token n'est pas vérifiée ici : si le token a expiré, l'API répondra 401 au prochain appel, et le gestionnaire central s'en occupera (voir 9.5).

### 9.3 [`EnsureAdmin`](frontend/pagestock/app/Http/Middleware/EnsureAdmin.php) : « est-il admin ? »

```php
public function handle(Request $request, Closure $next): Response
{
    if (session('role') !== 'ADMIN') {
        abort(403);
    }
    return $next($request);
}
```

**Ce middleware sert uniquement au confort d'utilisation** : il évite de montrer à un USER des pages admin qui ne fonctionneraient pas. La vraie sécurité est dans Spring (`hasRole("ADMIN")`). Même si quelqu'un trafiquait la session Laravel pour y mettre `role = ADMIN`, l'API relirait son vrai rôle en base et répondrait 403.

### 9.4 Affichage selon la session ([navigation.blade.php](frontend/pagestock/resources/views/components/navigation.blade.php))

```blade
@if(session()->has('token'))
    <x-nav-bar-element url="/reservations" label="Mijn reservaties" />
@endif
@if(session('role') === 'ADMIN')
    <x-nav-bar-element url="/admin/reservations" label="Admin" />
@endif

@if(session()->has('token'))
    <form method="POST" action="{{ route('logout') }}">
        @csrf
        <button type="submit">Uitloggen</button>
    </form>
@else
    <a href="{{ route('login') }}">Inloggen</a>
@endif
```

### 9.5 Gestion centrale du 401 ([bootstrap/app.php](frontend/pagestock/bootstrap/app.php))

```php
->withExceptions(function (Exceptions $exceptions): void {
    $exceptions->render(function (RequestException $e) {          // levée par api()->throwIf(401)
        if ($e->response->status() === 401) {
            session()->forget(['token', 'role']);
            return redirect()->route('login')->with('error', 'Je sessie is verlopen. Log opnieuw in.');
        }
    });
})
```

Quand l'API répond 401 à n'importe quel appel fait avec `$this->api()`, l'utilisateur est déconnecté côté Laravel et renvoyé au login. **Aucun controller ne gère le 401 lui-même** : la logique est écrite une seule fois.

### 9.6 CSRF côté Laravel

Tous les formulaires POST/PUT/PATCH/DELETE contiennent `@csrf`, qui génère un champ caché avec un jeton propre à la session. Laravel refuse (erreur 419) un formulaire envoyé sans ce jeton. Cela empêche un autre site de faire envoyer un formulaire au nom de l'utilisateur, en profitant de son cookie de session.

### 9.7 Où s'affichent les messages ?

| Message | Mis par | Affiché par |
|---|---|---|
| Erreur de validation d'un champ | `$request->validate(...)` | `@error('champ')` sous le champ, et dans la boîte rouge `<x-flash/>` |
| « E-mailadres of wachtwoord is fout. » | `withErrors(['email' => ...])` | sous le champ e-mail, et dans `<x-flash/>` |
| Message 409 de l'inscription | `withErrors(['error' => ...])` | dans `<x-flash/>` (aucun champ ne s'appelle `error`) |
| « Account aangemaakt… » | `->with('success', ...)` | page de login |
| « U bent niet ingelogd… », « Je sessie is verlopen… » | `->with('error', ...)` | page de login (bloc `session('error')`) |

---

## 10. Déconnexion

```php
// Laravel AuthController::logout   (route POST /logout)
public function logout(Request $request)
{
    $request->session()->forget(['token', 'role']);
    $request->session()->invalidate();          // (1)
    $request->session()->regenerateToken();     // (2)

    return redirect()->route('catalog.index');
}
```

1. `invalidate()` vide **toute** la session (token, rôle, panier) et crée un nouvel identifiant de session.
2. Un nouveau jeton CSRF est généré.

**L'API n'est pas appelée**, parce qu'un JWT ne peut pas être annulé côté serveur : Spring ne garde aucune liste de tokens. Ce n'est pas grave ici, car le token n'a jamais quitté le serveur Laravel. Une fois effacé de la session, plus personne ne l'a, et de toute façon il expire après 24 h.

**Pourquoi un POST et pas un simple lien ?** Avec un lien `GET /logout`, n'importe quel site pourrait déconnecter l'utilisateur avec une simple balise `<img src="http://localhost:8000/logout">`. Un POST avec `@csrf` empêche ça.

---

## 11. Durées de vie : token JWT et session Laravel

Il y a **deux** horloges :

| | Durée | Réglage |
|---|---|---|
| Token JWT | 24 h après le login, **fixe** | `jwt.expiration-ms` (backend) |
| Session Laravel | 120 min **d'inactivité** (chaque requête relance le compteur) | `SESSION_LIFETIME` (`.env` de Laravel) |

| Situation | Ce qui se passe |
|---|---|
| Inactif plus de 120 min | La session Laravel expire, donc plus de token : `EnsureApiToken` renvoie vers `/login` avec « U bent niet ingelogd ». |
| Actif sans interruption pendant plus de 24 h | La session est vivante mais le JWT a expiré : l'API répond 401, et le gestionnaire central renvoie vers `/login` avec « Je sessie is verlopen ». |
| Redémarrage de Spring | Rien ne change, les tokens restent valables (*stateless*, même secret). |
| `jwt.secret` modifié | Tous les tokens existants deviennent invalides : 401 au prochain appel, retour au login. |
| Rôle modifié directement en base | **API** : effet immédiat (le rôle est relu à chaque requête). **Laravel** : `session('role')` garde l'ancienne valeur jusqu'à la reconnexion, donc les menus affichés peuvent ne pas correspondre. |
| Utilisateur supprimé en base | Le filtre JWT ne le trouve plus : requête anonyme, 401, déconnexion. |

En pratique, c'est donc presque toujours la session Laravel qui expire en premier.

---

## 12. Comptes de test et création des admins

[`DataSeeder`](backend/pagestock/src/main/java/com/example/pagestock/config/DataSeeder.java) s'exécute à chaque démarrage de Spring (`CommandLineRunner`) :

```java
seedUser("Test", "User",  "user@gmail.com",  "user1234",  "0470000001", Role.USER);
seedUser("Test", "Admin", "admin@gmail.com", "admin1234", "0470000002", Role.ADMIN);

private void seedUser(String firstName, String lastName, String email, String rawPassword,
                      String phoneNumber, Role role) {
    if (userRepository.existsByEmail(email)) {          // (1)
        return;
    }
    User user = new User(firstName, lastName, email, passwordEncoder.encode(rawPassword), phoneNumber);   // (2)
    user.setRole(role);                                 // (3)
    userRepository.save(user);
}
```

1. Si le compte existe déjà, on ne fait rien : pas de doublon, mais **pas de mise à jour non plus** (voir recette 14.9).
2. Le mot de passe doit être hashé ici aussi, sinon le login échouerait : BCrypt comparerait le mot de passe tapé à un « hash » qui n'en est pas un.
3. **C'est la seule façon de créer un admin.** L'inscription crée toujours des USER.

---

## 13. Récapitulatif des codes d'erreur

| Situation | Réponse de Spring | Ce que voit l'utilisateur dans Laravel |
|---|---|---|
| Inscription : champ vide, e-mail invalide, mot de passe < 8 | 400 *(normalement bloqué avant par Laravel)* | erreurs sous les champs |
| Inscription : mots de passe différents | 400 *(normalement bloqué avant par Laravel, `same:password`)* | erreur sous « Bevestig wachtwoord » |
| Inscription : e-mail déjà utilisé | 409 `"That email is already registered"` | message de Spring en haut du formulaire |
| Inscription : téléphone déjà utilisé | 409 `"A user with the same phone number already exists."` | message de Spring en haut du formulaire |
| Inscription réussie | 201 + `UserResponse` | page de login, message vert |
| Login : mauvais e-mail **ou** mauvais mot de passe | 401 (corps vide) | « E-mailadres of wachtwoord is fout. » |
| Login réussi | 200 `{token, role}` | catalogue |
| Route protégée sans token ou avec un token invalide/expiré | 401 | Laravel : retour au login, « Je sessie is verlopen » |
| Route admin avec un token USER | 403 | message d'erreur de la page (en pratique, `EnsureAdmin` bloque avant) |
| Page Laravel « connecté » sans être connecté | *(l'API n'est pas appelée)* | retour au login, « U bent niet ingelogd » |
| Page Laravel admin en étant USER | *(l'API n'est pas appelée)* | page 403 de Laravel |

---

## 14. Recettes : modifier un détail

### 14.1 Changer la durée de validité du token

`application.properties` :

```properties
jwt.expiration-ms=3600000      # 1 h  (= 60 × 60 × 1000)
```

Redémarre Spring. Les tokens déjà créés gardent leur ancienne date d'expiration, puisque `exp` est écrit dans le token au moment du login. Pense aussi à mettre à jour la Javadoc de `AuthController.login` (« 24 uur ») et le README.

### 14.2 Changer la durée de la session Laravel

`.env` de Laravel :

```dotenv
SESSION_LIFETIME=30              # 30 minutes d'inactivité
SESSION_EXPIRE_ON_CLOSE=true     # (optionnel) déconnecté à la fermeture du navigateur
```

Puis `php artisan config:clear` si la config était en cache.

### 14.3 Rendre une route publique, connectée ou admin

Tout se passe dans `SecurityConfig.securityFilterChain`. **Rappel : la première règle qui correspond l'emporte.**

- **Nouvel endpoint pour les utilisateurs connectés** (par exemple `GET /users/me`) : il n'y a rien à faire, c'est la règle `anyRequest().authenticated()` qui s'applique.
- **Nouvel endpoint réservé aux admins** (par exemple `/stats/**`) : ajoute une ligne **avant** `anyRequest()` :

  ```java
  .requestMatchers("/stats/**").hasRole("ADMIN")
  .anyRequest().authenticated())
  ```

- **Rendre `GET /authors` réservé aux admins** : retire `"/authors/**"` de la règle 2 (le `GET ... permitAll()`). Sinon, la règle 2 correspond en premier et la route reste publique. La règle 5 s'en chargera ensuite.
- **Ouvrir une route à tout le monde** (par exemple `GET /reservations/stats`) : ajoute un `permitAll()` **avant** les règles qui la bloqueraient.

Côté Laravel, il faut aussi placer la route dans le bon groupe de `routes/web.php` (hors groupe, dans `EnsureApiToken`, ou dans `EnsureAdmin`) et utiliser `$this->api()` si la route Spring est protégée.

### 14.4 Changer la longueur minimale du mot de passe (par exemple 10)

Il y a trois endroits à garder cohérents :

```java
// RegisterRequest.java (Spring)
@NotBlank(message = "Password can not be empty.")
@Size(min = 10, message = "Password must be at least 10 characters.")
String password,

@NotBlank(message = "Password can not be empty.")
@Size(min = 10, message = "Password must be at least 10 characters.")
String confirmPassword,
```

```php
// AuthController::register (Laravel)
'password' => 'required|min:10',
```

```blade
{{-- register.blade.php --}}
<label for="password" ...>Wachtwoord (min. 10 tekens)</label>
```

Ne touche **pas** à `LoginRequest` : les anciens comptes, créés avec 8 caractères, doivent pouvoir continuer à se connecter.

### 14.5 Ajouter un rôle (par exemple `EMPLOYEE`)

1. `Role.java` : ajoute `EMPLOYEE`.
2. `SecurityConfig` : par exemple `.hasAnyRole("ADMIN", "EMPLOYEE")` sur `/reservations/*/pickup`. Attention à l'ordre des règles : la règle 5 contient déjà `/reservations/*/pickup` avec `hasRole("ADMIN")`. Il faut donc le retirer de la règle 5 et créer une règle à part, placée avant.
3. `DataSeeder` : `seedUser("Test", "Employee", "employee@gmail.com", "employee1234", "0470000003", Role.EMPLOYEE);`
4. Laravel : `EnsureAdmin` teste `!== 'ADMIN'`. Crée un nouveau middleware, ou utilise `in_array(session('role'), ['ADMIN', 'EMPLOYEE'])`, et adapte la navigation.
5. Rien à changer dans `UserService.login` ni dans `CustomUserDetailService` : ils fonctionnent avec n'importe quel nom de rôle.
6. **Piège possible avec la base** : avec MySQL, Hibernate crée souvent la colonne `role` en type `enum('USER','ADMIN')`, et `ddl-auto=update` **ne modifie pas** une colonne qui existe déjà. Si l'enregistrement d'un `EMPLOYEE` échoue (« Data truncated for column 'role' »), vérifie avec `SHOW CREATE TABLE users;` et corrige à la main :

   ```sql
   ALTER TABLE users MODIFY role ENUM('USER','ADMIN','EMPLOYEE') NOT NULL;
   ```

### 14.6 Ajouter un champ à l'inscription (par exemple une adresse)

1. `User.java` : nouveau champ + getter/setter (+ `@NotBlank` / `@Size` si nécessaire). Hibernate ajoutera la colonne (`ddl-auto=update`).
2. `RegisterRequest.java` : nouveau paramètre avec ses annotations de validation.
3. `UserService.register` : `user.setAddress(registerRequest.address().trim());`
4. `UserResponse.java` + `UserService.toResponse` : si l'adresse doit être renvoyée.
5. Laravel `AuthController::register` : `'address' => 'required|max:255',`. La clé doit avoir **exactement** le même nom que dans le record Java.
6. `register.blade.php` : un `<input name="address" value="{{ old('address') }}">` + `@error('address')`.
7. Les comptes existants (dont ceux du `DataSeeder`) auront `NULL` dans la nouvelle colonne. Si le champ porte `@NotBlank` dans l'entité, il faudra aussi compléter `DataSeeder.seedUser`.

### 14.7 Afficher « Bonjour, Prénom » après la connexion

Le token ne contient que l'e-mail. Le plus simple est d'ajouter le prénom à la réponse du login.

```java
// LoginResponse.java
public record LoginResponse(String token, String role, String firstName) {}

// UserService.login, après le calcul de role
User user = userRepository.findByEmail(userDetails.getUsername()).orElseThrow();
return new LoginResponse(jwtService.generateToken(userDetails), role, user.getFirstName());
```

```php
// Laravel AuthController::login
session([
    'token' => $response->json('token'),
    'role' => $response->json('role'),
    'firstName' => $response->json('firstName'),
]);
```

```blade
{{-- navigation.blade.php, dans le @if(session()->has('token')) --}}
<span class="text-sm text-gray-600">Hallo, {{ session('firstName') }}</span>
```

`{{ }}` échappe le HTML, donc aucun risque de XSS si quelqu'un met du code dans son prénom. Le `invalidate()` du logout efface aussi `firstName`. Dans `bootstrap/app.php`, pense à ajouter `'firstName'` au `forget([...])`.

### 14.8 Revenir à la page demandée après le login

Aujourd'hui, l'utilisateur atterrit toujours sur le catalogue. Pour le renvoyer vers la page qu'il voulait ouvrir :

```php
// EnsureApiToken : guest() mémorise l'URL demandée (url.intended) dans la session
return redirect()->guest(route('login'))->with('error', 'U bent niet ingelogd. Log in of register.');

// AuthController::login : revient à cette URL, ou au catalogue par défaut
return redirect()->intended(route('catalog.index'));
```

Pour rediriger les admins vers leur panneau :

```php
if ($response->json('role') === 'ADMIN') {
    return redirect()->route('admin.reservations');
}
return redirect()->route('catalog.index');
```

### 14.9 Changer le mot de passe d'un compte de test, ou promouvoir un utilisateur en admin

`DataSeeder` ne met **pas à jour** un compte qui existe déjà. Modifier `"admin1234"` dans le code ne change donc rien si le compte existe. Deux possibilités :

```sql
-- supprimer le compte, puis redémarrer Spring pour qu'il soit recréé
-- (attention si ce compte a des réservations ou des reviews)
DELETE FROM users WHERE email = 'admin@gmail.com';

-- ou promouvoir un compte existant en admin
UPDATE users SET role = 'ADMIN' WHERE email = 'jan@mail.com';
```

Après un `UPDATE` du rôle, l'API applique le nouveau rôle immédiatement, mais l'utilisateur doit **se reconnecter** pour que Laravel mette à jour `session('role')` et affiche les menus admin.

### 14.10 Changer les messages

| Message | Où |
|---|---|
| « E-mailadres of wachtwoord is fout. » | Laravel `AuthController::login` |
| « Account aangemaakt, je kan nu inloggen. » | Laravel `AuthController::register` |
| « U bent niet ingelogd… » | Laravel `EnsureApiToken` |
| « Je sessie is verlopen… » | Laravel `bootstrap/app.php` |
| Messages de validation de l'API | annotations (`message = "..."`) dans `RegisterRequest` / `LoginRequest` |
| « That email is already registered », etc. | constructeurs des exceptions dans `exceptions/` |

### 14.11 Limiter les tentatives de connexion (anti brute-force)

Une seule ligne dans Laravel, grâce au middleware `throttle` qui existe déjà :

```php
// routes/web.php : 5 tentatives par minute, au-delà → erreur 429
Route::post('/login', [AuthController::class, 'login'])->middleware('throttle:5,1');
```

Cela protège le formulaire, mais pas l'API appelée directement (avec Postman, par exemple). Pour protéger l'API aussi, il faudrait un compteur côté Spring.

### 14.12 Changer le secret JWT

Remplace `jwt.secret` par une autre chaîne d'**au moins 32 caractères**, puis redémarre Spring. Tous les tokens en circulation deviennent invalides, et chaque utilisateur sera renvoyé vers le login au prochain appel protégé. C'est d'ailleurs la seule façon de « déconnecter tout le monde » d'un coup.

---

## 15. Questions probables du jury

**Pourquoi un JWT et pas une session côté Spring ?**
L'API est *stateless* : elle ne garde rien en mémoire entre deux requêtes. N'importe quel client peut l'utiliser avec le token, et redémarrer le serveur ne déconnecte personne. Le token est signé, donc impossible à falsifier sans la clé secrète.

**Que contient le token ? Peut-on le lire ? Le modifier ?**
Seulement l'e-mail (`sub`), la date de création et la date d'expiration. Tout le monde peut le lire (c'est du Base64), mais personne ne peut le modifier : la signature ne correspondrait plus.
🇳🇱 *"Het token bevat alleen het e-mailadres en de vervaldatum. Iedereen kan het lezen, maar niemand kan het aanpassen zonder de geheime sleutel, want dan klopt de handtekening niet meer."*

**Pourquoi recharger l'utilisateur en base à chaque requête ? Pourquoi le rôle n'est pas dans le token ?**
Pour qu'un changement de rôle s'applique tout de suite et qu'un utilisateur supprimé ne puisse plus entrer. Si le rôle était dans le token, un utilisateur rétrogradé garderait ses droits d'admin pendant 24 h. Le prix : un `SELECT` de plus par requête, ce qui est négligeable ici.
🇳🇱 *"Bij elke request laad ik de gebruiker opnieuw uit de database. Zo geldt een gewijzigde rol meteen, en kan een verwijderde gebruiker niet meer binnen."*

> Si on te demande comment mettre le rôle dans le token : dans `generateToken`, ajouter `.claim("role", ...)`. Dans le filtre, on pourrait alors lire le rôle depuis le token au lieu d'appeler `loadUserByUsername`. On gagne une requête SQL, mais on perd l'effet immédiat d'un changement de rôle.

**Quelle différence entre 401 et 403 ?**
401 : je ne sais pas qui tu es (pas de token, ou token invalide). 403 : je sais qui tu es, mais ton rôle ne suffit pas.
🇳🇱 *"401 betekent: ik weet niet wie je bent. 403 betekent: ik weet wie je bent, maar je hebt niet de juiste rol."*

**Pourquoi le même message pour un e-mail inconnu et un mauvais mot de passe ?**
Sinon, un attaquant pourrait découvrir quels e-mails ont un compte (*user enumeration*). Spring le fait déjà de lui-même : il transforme `UsernameNotFoundException` en `BadCredentialsException`, ce qui donne le même 401 dans les deux cas. Et Laravel affiche un message unique.
🇳🇱 *"Ik geef dezelfde foutmelding voor een fout e-mailadres en een fout wachtwoord, zodat een aanvaller niet kan raden welke e-mailadressen bestaan."*

**Où est stocké le token ? Pourquoi pas dans le navigateur ?**
Dans la session Laravel, côté serveur. Le navigateur n'a qu'un cookie de session. Le JWT n'est jamais accessible en JavaScript, donc il ne peut pas être volé par une faille XSS. Et comme c'est Laravel (le serveur) qui appelle l'API, pas besoin de configurer CORS.

**Peut-on révoquer un token ?**
Non, pas avant son expiration : c'est la limite des JWT *stateless*. Au logout, on efface la session Laravel. Le token n'a jamais quitté le serveur, et il expire après 24 h. Avec plus de temps : un token plus court + un *refresh token*, ou une liste noire de tokens en base.
🇳🇱 *"Een JWT kan niet ingetrokken worden. Bij het uitloggen wis ik de Laravel-sessie. Het token heeft de server nooit verlaten en verloopt na 24 uur."*

**Pourquoi CSRF est désactivé dans Spring mais actif dans Laravel ?**
CSRF exploite les cookies envoyés automatiquement par le navigateur. L'API ne fonctionne pas avec des cookies (le token est mis explicitement dans un header), alors que Laravel, lui, utilise un cookie de session.

**Pourquoi `/error` est-il public ?**
Spring Boot redirige en interne vers `/error` pour construire les réponses d'erreur. S'il était protégé, un 400 ou un 409 sur une route publique (comme `/auth/register`) deviendrait un 401.

**Pourquoi `EnsureAdmin` dans Laravel, si Spring vérifie déjà ?**
Pour l'expérience utilisateur : ne pas montrer de pages inutilisables. La sécurité réelle est dans Spring, qui relit le rôle en base à chaque requête.
🇳🇱 *"De middleware in Laravel is alleen voor de gebruikerservaring. De echte beveiliging zit in Spring: elke request wordt daar opnieuw gecontroleerd."*

**Pourquoi BCrypt ?**
Hash à sens unique, avec sel (deux mots de passe identiques ne donnent pas le même hash), et volontairement lent (difficile à attaquer par force brute).

**Pourquoi `session()->regenerate()` après le login ?**
Contre la *session fixation* : l'identifiant de session d'avant le login ne vaut plus rien après.

**Comment crée-t-on un admin ?**
Uniquement via le `DataSeeder` (ou directement en base). L'inscription crée toujours un `USER`, et `RegisterRequest` n'a pas de champ `role`.

**Où trouve-t-on l'utilisateur connecté dans un controller Spring ?**
Avec le paramètre `Authentication authentication` : `authentication.getName()` donne l'e-mail. On ne fait jamais confiance à un e-mail ou un id envoyé dans le body.

**Quels design patterns ?**
*Chain of Responsibility* (filtres Spring, middlewares Laravel), injection de dépendances (beans), DTO (`LoginRequest`, `LoginResponse`…), *Strategy* (`PasswordEncoder` est une interface : on pourrait remplacer BCrypt par Argon2 sans toucher au reste du code).

---

## 16. Limites connues

Elles sont déjà notées dans `backend/pagestock/BUGS_A_VERIFIER.md`. Mieux vaut les connaître que les découvrir devant le jury :

- **Pas de révocation des JWT** (voir 15).
- **Pas de limite de tentatives de connexion** (voir recette 14.11).
- **Header `Authorization: Bearer ` avec un token vide** (via Postman) : probablement une erreur 500 au lieu d'un 401, parce que le `catch` du filtre n'attrape pas `IllegalArgumentException`. Laravel n'envoie jamais ce cas.
- **Le token est décodé deux fois** dans le filtre (`extractEmail` puis `isTokenValid`), et le test `getExpiration().after(...)` est redondant, puisque `parseSignedClaims` vérifie déjà l'expiration. Ça fonctionne, c'est juste du travail en double.
- **Quelques commentaires périmés** dans les classes de sécurité (par exemple « Dinsdag controleert… » dans `CustomUserDetailService`).

---

## 17. Tester à la main avec Postman

1. **Login**
   `POST http://localhost:8080/auth/login`, avec le body JSON :
   ```json
   { "email": "admin@gmail.com", "password": "admin1234" }
   ```
   Réponse : `{ "token": "eyJhbGciOiJIUzI1NiJ9...", "role": "ADMIN" }`
2. **Appel protégé**
   `POST http://localhost:8080/authors` avec le header `Authorization: Bearer eyJhbGciOiJIUzI1NiJ9...` et le body `{ "name": "Test" }` donne **201**.
3. **Vérifications**
   - sans header : **401** ;
   - avec un token modifié d'un seul caractère : **401** ;
   - avec le token de `user@gmail.com` : **403** ;
   - `GET /books` sans token : **200**.
4. **Bonus** : colle le token sur jwt.io pour montrer son contenu (`sub`, `iat`, `exp`) et le fait que le rôle n'y figure pas.
