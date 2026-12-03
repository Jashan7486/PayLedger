package dev.payledger;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.web.bind.annotation.*;

@SpringBootApplication
@RestController
public class PayLedger {
    public static void main(String[] args) { SpringApplication.run(PayLedger.class, args); }
    @GetMapping("/health") public java.util.Map<String,String> health() { return java.util.Map.of("status","up"); }
}
