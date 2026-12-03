package dev.payledger.auth;

import java.time.Instant;
import java.util.*;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.*;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/auth")
public class Auth {
    public record Credentials(@NotNull @Pattern(regexp="[a-z][a-z0-9-]{2,31}") String handle,
                              @NotNull @Size(min=10,max=64) String password) {}
    public record Session(String token, String handle) {}
    private final JdbcTemplate db;
    private final BCryptPasswordEncoder passwords;
    private final JwtEncoder jwt;
    private final String dummyHash;
    private final AuthBudget budget;
    public Auth(JdbcTemplate db, BCryptPasswordEncoder passwords, JwtEncoder jwt, AuthBudget budget) {
        this.budget=budget; this.db=db; this.passwords=passwords; this.jwt=jwt;
        this.dummyHash=passwords.encode(UUID.randomUUID().toString());
    }
    private Session session(UUID id,String handle) {
        Instant now=Instant.now();
        var claims=JwtClaimsSet.builder().issuer("payledger").subject(id.toString())
            .issuedAt(now).expiresAt(now.plusSeconds(3600)).build();
        var header=JwsHeader.with(MacAlgorithm.HS256).build();
        return new Session(jwt.encode(JwtEncoderParameters.from(header,claims)).getTokenValue(),handle);
    }
    private void checkLength(Credentials c) {
        if(c.password().getBytes(java.nio.charset.StandardCharsets.UTF_8).length>72)
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"Password exceeds 72 UTF-8 bytes");
    }
    @PostMapping("/register") @Transactional @ResponseStatus(HttpStatus.CREATED)
    public Session register(@Valid @RequestBody Credentials c) {
        budget.acquire(); checkLength(c);
        UUID id;
        try {
            id=db.queryForObject("INSERT INTO wallet(handle,password_hash) VALUES (?,?) RETURNING id",
                UUID.class,c.handle(),passwords.encode(c.password()));
        } catch (DuplicateKeyException e) { throw new ResponseStatusException(HttpStatus.CONFLICT,"Handle unavailable"); }
        db.queryForObject("SELECT post_transfer((SELECT id FROM wallet WHERE handle='@treasury'),?,100000,?)",
            UUID.class,id,UUID.randomUUID());
        return session(id,c.handle());
    }
    @PostMapping("/login")
    public Session login(@Valid @RequestBody Credentials c) {
        budget.acquire(); checkLength(c);
        var users=db.queryForList("SELECT id,password_hash FROM wallet WHERE handle=? AND password_hash IS NOT NULL",c.handle());
        String hash=users.isEmpty()?dummyHash:(String)users.getFirst().get("password_hash");
        if(!passwords.matches(c.password(),hash) || users.isEmpty())
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED,"Invalid credentials");
        return session((UUID)users.getFirst().get("id"),c.handle());
    }
}
