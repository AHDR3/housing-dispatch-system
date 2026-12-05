package bntu.service;

import bntu.dao.UserDao;
import bntu.dto.Actor;
import bntu.exception.AuthenticationException;
import bntu.model.UserAccount;

import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.Locale;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.logging.Logger;
import java.util.regex.Pattern;

public final class AuthService implements AuthenticationService {
    private static final Logger LOG = Logger.getLogger(AuthService.class.getName());
    private static final Pattern LOGIN_PATTERN = Pattern.compile("[a-z0-9._-]{3,30}");
    private final UserDao users;
    private final PasswordHasher passwords = new PasswordHasher();
    private final ConcurrentMap<String, Session> sessions = new ConcurrentHashMap<>();
    private final SecureRandom random = new SecureRandom();
    private final Clock clock;
    private final Duration lifetime;

    public AuthService(UserDao users, Clock clock, Duration lifetime) {
        this.users = users;
        this.clock = clock;
        this.lifetime = lifetime;
    }

    @Override
    public Login login(String login, String password) {
        String username = login == null ? "" : login.strip().toLowerCase(Locale.ROOT);
        if (!LOGIN_PATTERN.matcher(username).matches() || password == null
                || password.isBlank() || password.length() > 128) {
            throw wrongCredentials();
        }

        UserAccount account = users.findByLogin(username).orElse(null);
        // Для неизвестного логина выполняется такая же проверка хеша.
        byte[] salt = account == null ? new byte[16] : account.salt();
        byte[] hash = account == null ? new byte[32] : account.passwordHash();
        if (!passwords.matches(password, salt, hash) || account == null) {
            throw wrongCredentials();
        }

        byte[] bytes = new byte[32];
        random.nextBytes(bytes);
        String token = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
        sessions.put(token, new Session(account.actor(), clock.instant().plus(lifetime)));
        LOG.info(() -> "Вход сотрудника " + account.actor().login() + ".");
        return new Login(token, account.actor());
    }

    @Override
    public Actor requireActor(String token) {
        Session session = token == null ? null : sessions.get(token);
        if (session == null) {
            throw new AuthenticationException("Войдите в систему.");
        }
        if (!clock.instant().isBefore(session.expiresAt())) {
            sessions.remove(token, session);
            throw new AuthenticationException("Сеанс истёк. Войдите в систему ещё раз.");
        }
        return session.actor();
    }

    @Override
    public void logout(String token) {
        if (token != null) {
            sessions.remove(token);
        }
    }

    public void removeExpiredSessions() {
        Instant now = clock.instant();
        sessions.entrySet().removeIf(entry -> !now.isBefore(entry.getValue().expiresAt()));
    }

    private static AuthenticationException wrongCredentials() {
        return new AuthenticationException("Неверный логин или пароль.");
    }

    private record Session(Actor actor, Instant expiresAt) {
    }
}
