package dev.payledger.ledger;

import java.util.*;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;

@RestController
@RequestMapping("/api")
@SecurityRequirement(name="walletToken")
public class Wallet {
    public record Payment(@NotNull @Pattern(regexp="[a-z][a-z0-9-]{2,31}") String recipient,
                          @NotNull @Min(1) @Max(100000000) Long amount) {}
    public record Receipt(UUID id,String sender,String recipient,long amount,java.time.Instant createdAt) {}
    public record Snapshot(String handle,long balance,List<Receipt> activity) {}
    private final JdbcTemplate db;
    public Wallet(JdbcTemplate db) { this.db=db; }
    private static final String SELECT_RECEIPT = """
        SELECT t.id,s.handle,r.handle,t.amount,t.created_at FROM transfer t
        JOIN wallet s ON s.id=t.sender JOIN wallet r ON r.id=t.recipient
        """;
    private static Receipt receipt(java.sql.ResultSet row,int index) throws java.sql.SQLException {
        return new Receipt(row.getObject(1,UUID.class),row.getString(2),row.getString(3),row.getLong(4),row.getTimestamp(5).toInstant());
    }
    @GetMapping("/wallet") @Transactional(readOnly=true,isolation=org.springframework.transaction.annotation.Isolation.REPEATABLE_READ)
    public Snapshot wallet(@AuthenticationPrincipal Jwt token) {
        UUID id=UUID.fromString(token.getSubject());
        var wallet=db.queryForMap("SELECT handle,balance FROM wallet WHERE id=?",id);
        var activity=db.query(SELECT_RECEIPT+" WHERE t.sender=? OR t.recipient=? ORDER BY t.created_at DESC,t.id DESC LIMIT 50",
            Wallet::receipt,id,id);
        return new Snapshot((String)wallet.get("handle"),(Long)wallet.get("balance"),activity);
    }
    @PostMapping("/transfers") @Transactional
    public Receipt transfer(@AuthenticationPrincipal Jwt token,@RequestHeader("Idempotency-Key") UUID key,
                            @Valid @RequestBody Payment payment) {
        var id=db.queryForObject("SELECT post_transfer(?,(SELECT id FROM wallet WHERE handle=?),?,?)",UUID.class,
            UUID.fromString(token.getSubject()),payment.recipient(),payment.amount(),key);
        return db.queryForObject(SELECT_RECEIPT+" WHERE t.id=?",Wallet::receipt,id);
    }
}
