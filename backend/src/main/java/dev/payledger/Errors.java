package dev.payledger;

import java.sql.SQLException;
import java.util.Map;
import org.springframework.dao.DataAccessException;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestControllerAdvice
public class Errors {
    @ExceptionHandler(ResponseStatusException.class)
    ResponseEntity<?> status(ResponseStatusException ex) {
        return ResponseEntity.status(ex.getStatusCode()).body(Map.of("message",ex.getReason()));
    }
    @ExceptionHandler(DataAccessException.class)
    ResponseEntity<?> database(DataAccessException ex) {
        if(ex.getMostSpecificCause() instanceof SQLException sql) {
            return switch(String.valueOf(sql.getSQLState())) {
                case "P1001" -> error(400,"Choose another wallet");
                case "P1002" -> error(404,"Wallet not found");
                case "P1003" -> error(409,"Key already used for another transfer");
                case "P1004" -> error(422,"Insufficient funds");
                default -> throw ex;
            };
        }
        throw ex;
    }
    private ResponseEntity<?> error(int code,String message) {
        return ResponseEntity.status(code).body(Map.of("message",message));
    }
}
