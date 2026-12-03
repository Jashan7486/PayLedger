package dev.payledger;

import java.util.*;
import java.util.concurrent.*;
import java.util.function.IntFunction;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.*;
import org.springframework.jdbc.core.JdbcTemplate;

@SpringBootTest(webEnvironment=SpringBootTest.WebEnvironment.RANDOM_PORT)
class WalletTest {
    @Autowired TestRestTemplate http;
    @Autowired JdbcTemplate db;
    record User(String handle,String token) {}
    private static final String PASSWORD="test-only-password";
    private User user() {
        String handle="u"+UUID.randomUUID().toString().replace("-","").substring(0,20);
        var response=http.postForEntity("/api/auth/register",Map.of("handle",handle,"password",PASSWORD),Map.class);
        assertEquals(201,response.getStatusCode().value());
        return new User(handle,(String)response.getBody().get("token"));
    }
    private ResponseEntity<Map> send(User from,String to,long amount,UUID key) {
        var headers=new HttpHeaders();
        headers.setBearerAuth(from.token()); headers.set("Idempotency-Key",key.toString());
        return http.postForEntity("/api/transfers",new HttpEntity<>(Map.of("recipient",to,"amount",amount),headers),Map.class);
    }
    private long balance(User user) {
        return db.queryForObject("SELECT balance FROM wallet WHERE handle=?",Long.class,user.handle());
    }
    private List<ResponseEntity<Map>> race(int count,IntFunction<ResponseEntity<Map>> work) throws Exception {
        try(var pool=Executors.newVirtualThreadPerTaskExecutor()){
            var start=new CountDownLatch(1);
            List<Future<ResponseEntity<Map>>> futures=new ArrayList<>();
            for(int i=0;i<count;i++){
                final int index=i;
                futures.add(pool.submit(()->{start.await();return work.apply(index);}));
            }
            start.countDown();
            var results=new ArrayList<ResponseEntity<Map>>();
            for(var future:futures) results.add(future.get(30,TimeUnit.SECONDS));
            return results;
        }
    }
    @Test void loginAndProtectedWallet(){
        var u=user();
        assertEquals(401,http.getForEntity("/api/wallet",String.class).getStatusCode().value());
        assertEquals(401,http.postForEntity("/api/auth/login",Map.of("handle",u.handle(),"password","incorrect-password"),String.class).getStatusCode().value());
        var login=http.postForEntity("/api/auth/login",Map.of("handle",u.handle(),"password",PASSWORD),Map.class);
        var headers=new HttpHeaders();headers.setBearerAuth((String)login.getBody().get("token"));
        var view=http.exchange("/api/wallet",HttpMethod.GET,new HttpEntity<>(headers),Map.class);
        assertEquals(100000,view.getBody().get("balance"));
    }
    @Test void rejectedPaymentsLeaveBalanceIntact(){
        var u=user();
        assertEquals(400,send(u,u.handle(),10,UUID.randomUUID()).getStatusCode().value());
        assertEquals(404,send(u,"missing-"+UUID.randomUUID().toString().substring(0,8),10,UUID.randomUUID()).getStatusCode().value());
        assertEquals(400,send(u,"demo-store",0,UUID.randomUUID()).getStatusCode().value());
        assertEquals(422,send(u,"demo-store",100001,UUID.randomUUID()).getStatusCode().value());
        assertEquals(100000,balance(u));
    }
    @Test void failedJournalInsertRollsBackBothBalanceUpdates(){
        var dest=user();
        long treasuryBefore=db.queryForObject("SELECT balance FROM wallet WHERE handle='@treasury'",Long.class);
        // This bypasses HTTP validation to exercise a database failure after BOTH balance updates.
        assertThrows(org.springframework.dao.DataIntegrityViolationException.class,()->db.queryForObject(
            "SELECT post_transfer((SELECT id FROM wallet WHERE handle='@treasury'),(SELECT id FROM wallet WHERE handle=?),100000001,?)",
            UUID.class,dest.handle(),UUID.randomUUID()));
        assertEquals(100000,balance(dest));
        assertEquals(treasuryBefore,db.queryForObject("SELECT balance FROM wallet WHERE handle='@treasury'",Long.class));
    }
    @Test void concurrentReplayCreatesOneReceipt() throws Exception {
        var a=user(); var b=user(); var key=UUID.randomUUID();
        var results=race(32,i->send(a,b.handle(),500,key));
        assertTrue(results.stream().allMatch(r->r.getStatusCode().value()==200));
        assertEquals(1,results.stream().map(r->r.getBody().get("id")).distinct().count());
        assertEquals(409,send(a,b.handle(),501,key).getStatusCode().value());
        assertEquals(99500,balance(a)); assertEquals(100500,balance(b));
    }
    @Test void competingDebitsCannotOverdraw() throws Exception {
        var a=user(); var b=user();
        var results=race(32,i->send(a,b.handle(),10000,UUID.randomUUID()));
        assertEquals(10,results.stream().filter(r->r.getStatusCode().value()==200).count());
        assertEquals(22,results.stream().filter(r->r.getStatusCode().value()==422).count());
        assertEquals(0,balance(a));assertEquals(200000,balance(b));
        assertEquals(0,db.queryForObject("""
            SELECT count(*) FROM wallet w WHERE balance <>
            COALESCE((SELECT sum(delta) FROM ledger_entry WHERE wallet_id=w.id),0)
            """,Integer.class));
    }
    @Test void oppositeDirectionsCompleteWithoutDeadlock() throws Exception {
        var a=user();var b=user();
        var results=race(40,i->i%2==0?send(a,b.handle(),900,UUID.randomUUID()):send(b,a.handle(),900,UUID.randomUUID()));
        assertTrue(results.stream().allMatch(r->r.getStatusCode().value()==200));
        assertEquals(100000,balance(a));assertEquals(100000,balance(b));
    }
}
