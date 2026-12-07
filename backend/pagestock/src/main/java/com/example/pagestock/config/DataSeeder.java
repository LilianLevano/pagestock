package com.example.pagestock.config;

import com.example.pagestock.catalog.model.Author;
import com.example.pagestock.catalog.model.Book;
import com.example.pagestock.catalog.model.Category;
import com.example.pagestock.catalog.repository.AuthorRepository;
import com.example.pagestock.catalog.repository.BookRepository;
import com.example.pagestock.catalog.repository.CategoryRepository;
import com.example.pagestock.user.model.Role;
import com.example.pagestock.user.model.User;
import com.example.pagestock.user.repository.UserRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.CommandLineRunner;
import org.springframework.core.env.Environment;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.security.SecureRandom;
import java.time.LocalDate;
import java.util.Base64;
import java.util.List;
import java.util.Optional;
import java.util.Set;

/**
 * Vult de database met testdata bij het opstarten van de applicatie.
 * <p>
 * Maakt drie testaccounts aan als ze nog niet bestaan: {@code user@gmail.com} (rol {@code USER}),
 * {@code admin@gmail.com} (rol {@code ADMIN}) en {@code testadmin@test.com} (rol
 * {@code READONLY_ADMIN}). Dit is de enige manier om een beheerder aan te maken. Daarnaast worden
 * 5 categorieën, 12 auteurs en 8 boeken aangemaakt, maar alleen als er nog geen enkel boek in de
 * database staat. Zo ontstaan er geen dubbele gegevens bij een herstart.
 * <p>
 * In productie (profiel {@code prod}) zijn de wachtwoorden {@code user1234} en {@code admin1234}
 * publiek, want ze staan in de repository op GitHub. Daarom krijgen die twee testaccounts dan het
 * wachtwoord uit {@code pagestock.seed.admin-password} en {@code pagestock.seed.user-password},
 * of een willekeurig wachtwoord als die leeg zijn. Bestaan de accounts al, dan wordt hun
 * wachtwoord bij elke start opnieuw gezet, zodat een oud publiek wachtwoord nooit blijft werken.
 * <p>
 * {@code testadmin@test.com} houdt overal het publieke wachtwoord {@code Password1234}, ook in
 * productie: zo kan iedereen het adminpaneel bekijken. Dat is veilig omdat de rol
 * {@code READONLY_ADMIN} niets mag wijzigen (zie {@code SecurityConfig}).
 */
@Component
public class DataSeeder implements CommandLineRunner {

    private static final Logger log = LoggerFactory.getLogger(DataSeeder.class);
    private static final SecureRandom RANDOM = new SecureRandom();

    private final BookRepository bookRepository;
    private final AuthorRepository authorRepository;
    private final CategoryRepository categoryRepository;
    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;
    private final boolean production;
    private final String adminPassword;
    private final String userPassword;

    /**
     * Maakt de seeder aan met de benodigde afhankelijkheden.
     *
     * @param bookRepository     repository om boeken op te slaan
     * @param authorRepository   repository om auteurs op te slaan
     * @param categoryRepository repository om categorieën op te slaan
     * @param userRepository     repository om de testaccounts op te slaan
     * @param passwordEncoder    BCrypt-encoder om de wachtwoorden van de testaccounts te hashen
     * @param environment        omgeving van Spring; het profiel {@code prod} betekent productie
     * @param adminPassword      wachtwoord van {@code admin@gmail.com} in productie (leeg = willekeurig)
     * @param userPassword       wachtwoord van {@code user@gmail.com} in productie (leeg = willekeurig)
     */
    @Autowired
    public DataSeeder(BookRepository bookRepository, AuthorRepository authorRepository,
                      CategoryRepository categoryRepository, UserRepository userRepository,
                      PasswordEncoder passwordEncoder, Environment environment,
                      @Value("${pagestock.seed.admin-password:}") String adminPassword,
                      @Value("${pagestock.seed.user-password:}") String userPassword) {
        this.bookRepository = bookRepository;
        this.authorRepository = authorRepository;
        this.categoryRepository = categoryRepository;
        this.userRepository = userRepository;
        this.passwordEncoder = passwordEncoder;
        this.production = environment.matchesProfiles("prod");
        this.adminPassword = adminPassword;
        this.userPassword = userPassword;
    }

    /**
     * Maakt de testaccounts en, als de database nog geen boeken bevat, de testcatalogus aan.
     *
     * @param args command-line argumenten van de applicatie (niet gebruikt)
     */
    @Override
    public void run(String... args) {
        seedUser("Test", "User", "user@gmail.com",
                demoPassword("user@gmail.com", "user1234", userPassword), "0470000001", Role.USER);
        seedUser("Test", "Admin", "admin@gmail.com",
                demoPassword("admin@gmail.com", "admin1234", adminPassword), "0470000002", Role.ADMIN);
        // Geen demoPassword(): dit wachtwoord mag publiek zijn, het account kan alleen lezen
        seedUser("Test", "Admin (alleen lezen)", "testadmin@test.com",
                "Password1234", "0470000003", Role.READONLY_ADMIN);

        if (bookRepository.count() > 0) {
            return;
        }

        Category fiction = categoryRepository.save(new Category("Fiction"));
        Category fantasy = categoryRepository.save(new Category("Fantasy"));
        Category sciFi = categoryRepository.save(new Category("Science Fiction"));
        Category classics = categoryRepository.save(new Category("Classics"));
        Category computing = categoryRepository.save(new Category("Computer Science"));

        Author orwell = authorRepository.save(new Author("George Orwell"));
        Author rowling = authorRepository.save(new Author("J.K. Rowling"));
        Author tolkien = authorRepository.save(new Author("J.R.R. Tolkien"));
        Author herbert = authorRepository.save(new Author("Frank Herbert"));
        Author austen = authorRepository.save(new Author("Jane Austen"));
        Author pratchett = authorRepository.save(new Author("Terry Pratchett"));
        Author gaiman = authorRepository.save(new Author("Neil Gaiman"));
        Author martin = authorRepository.save(new Author("Robert C. Martin"));
        Author gamma = authorRepository.save(new Author("Erich Gamma"));
        Author helm = authorRepository.save(new Author("Richard Helm"));
        Author johnson = authorRepository.save(new Author("Ralph Johnson"));
        Author vlissides = authorRepository.save(new Author("John Vlissides"));

        bookRepository.saveAll(List.of(
                book("9780451524935", "1984", "A dystopian novel about Big Brother and total surveillance.",
                        "9.99", LocalDate.of(1949, 6, 8), 10L, classics, Set.of(orwell)),
                book("9780747532699", "Harry Potter and the Philosopher's Stone", "A boy discovers he is a wizard.",
                        "12.50", LocalDate.of(1997, 6, 26), 5L, fantasy, Set.of(rowling)),
                book("9780547928227", "The Hobbit", "Bilbo Baggins joins a quest to reclaim a dwarf kingdom.",
                        "11.00", LocalDate.of(1937, 9, 21), 3L, fantasy, Set.of(tolkien)),
                book("9780441172719", "Dune", "Politics, religion and ecology on the desert planet Arrakis.",
                        "14.99", LocalDate.of(1965, 8, 1), 2L, sciFi, Set.of(herbert)),
                book("9780141439518", "Pride and Prejudice", "Elizabeth Bennet and Mr Darcy in Regency England.",
                        "7.99", LocalDate.of(1813, 1, 28), 0L, classics, Set.of(austen)),
                book("9780060853983", "Good Omens", "An angel and a demon try to stop the apocalypse.",
                        "10.99", LocalDate.of(1990, 5, 1), 4L, fiction, Set.of(pratchett, gaiman)),
                book("9780132350884", "Clean Code", "A handbook of agile software craftsmanship.",
                        "39.99", LocalDate.of(2008, 8, 1), 6L, computing, Set.of(martin)),
                book("9780201633610", "Design Patterns", "The classic catalogue of 23 object-oriented design patterns.",
                        "49.99", LocalDate.of(1994, 10, 31), 1L, computing, Set.of(gamma, helm, johnson, vlissides))
        ));
    }

    /**
     * Kiest het wachtwoord van een testaccount: het gekende testwachtwoord buiten productie, en in
     * productie het ingestelde wachtwoord, of een willekeurig wachtwoord als er geen is ingesteld.
     *
     * @param email              e-mailadres van het testaccount (alleen voor de log)
     * @param developmentPassword wachtwoord buiten productie, bv. {@code admin1234}
     * @param configuredPassword wachtwoord uit de configuratie voor productie; mag leeg zijn
     * @return het wachtwoord in platte tekst
     */
    private String demoPassword(String email, String developmentPassword, String configuredPassword) {
        if (!production) {
            return developmentPassword;
        }
        if (configuredPassword != null && !configuredPassword.isBlank()) {
            return configuredPassword;
        }
        log.warn("Geen wachtwoord ingesteld voor {}: het account krijgt een willekeurig wachtwoord.", email);
        // 24 willekeurige bytes = 32 tekens in Base64, onder de limiet van 72 bytes van BCrypt
        byte[] bytes = new byte[24];
        RANDOM.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    /**
     * Maakt een gebruiker aan, tenzij er al een gebruiker met dit e-mailadres bestaat. In productie
     * krijgt een bestaande gebruiker wel het nieuwe wachtwoord.
     *
     * @param firstName   voornaam
     * @param lastName    achternaam
     * @param email       e-mailadres, in kleine letters
     * @param rawPassword wachtwoord in platte tekst; wordt hier met BCrypt gehasht
     * @param phoneNumber telefoonnummer
     * @param role        rol van de gebruiker
     */
    private void seedUser(String firstName, String lastName, String email, String rawPassword,
                          String phoneNumber, Role role) {
        Optional<User> existing = userRepository.findByEmail(email);
        if (existing.isPresent()) {
            // In productie het wachtwoord opnieuw zetten: een account dat nog met het publieke
            // wachtwoord (bv. admin1234) werd aangemaakt, mag daarmee niet meer binnenkomen.
            if (production) {
                User user = existing.get();
                user.setPassword(passwordEncoder.encode(rawPassword));
                userRepository.save(user);
            }
            return;
        }
        // Wachtwoord hashen met BCrypt, net zoals bij register; anders werkt login niet
        User user = new User(firstName, lastName, email, passwordEncoder.encode(rawPassword), phoneNumber);
        // Rol expliciet zetten (standaard is USER)
        user.setRole(role);
        userRepository.save(user);
    }

    /**
     * Maakt een boek aan (zonder het op te slaan) en koppelt de categorie en de auteurs.
     *
     * @param isbn        ISBN-nummer
     * @param title       titel
     * @param description beschrijving
     * @param price       prijs als tekst (bv. {@code "9.99"}), om afrondingsfouten van {@code double} te vermijden
     * @param published   publicatiedatum
     * @param stock       aantal exemplaren op voorraad
     * @param category    een al opgeslagen categorie
     * @param authors     al opgeslagen auteurs
     * @return het nieuwe, nog niet opgeslagen boek
     */
    private Book book(String isbn, String title, String description, String price, LocalDate published,
                      Long stock, Category category, Set<Author> authors) {
        // BigDecimal uit een String, zodat er geen afrondingsfouten van double in komen
        Book book = new Book(isbn, title, description, new BigDecimal(price), published, stock);
        book.setCategory(category);
        book.setAuthors(authors);
        return book;
    }
}