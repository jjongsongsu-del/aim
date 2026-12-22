package kr.aod.mdm;

import java.time.Instant;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import com.nimbusds.jose.*;
import com.nimbusds.jose.crypto.MACSigner;
import com.nimbusds.jwt.*;
import org.springframework.context.annotation.*;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.oauth2.jwt.*;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.web.bind.annotation.*;
import static org.springframework.security.config.Customizer.withDefaults;
import java.util.*;

@Configuration
class Security {
    @Bean SecretKey localKey() throws Exception {
        var generator = KeyGenerator.getInstance("HmacSHA256");
        generator.init(256);
        return generator.generateKey();
    }
    @Bean JwtDecoder decoder(SecretKey key) {
        return NimbusJwtDecoder.withSecretKey(key).build();
    }
    @Bean SecurityFilterChain mdmFilterChain(HttpSecurity http) throws Exception {
        return http.csrf(csrf -> csrf.disable())
            .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
            .authorizeHttpRequests(a -> a.requestMatchers("/api/v1/local/session","/api/v1/login","/api/v1/mode").permitAll()
                .requestMatchers("/api/**").authenticated().anyRequest().permitAll())
            .oauth2ResourceServer(s -> s.jwt(withDefaults()).authenticationEntryPoint((req,res,ex)->{
                res.setStatus(401);res.setContentType("application/json;charset=UTF-8");
                res.getWriter().write("{\"success\":false,\"errorCode\":\"AUTH0001\",\"message\":\"인증 정보가 없거나 만료되었습니다.\"}");
            })).build();
    }
}

@RestController

class LocalSession {
    private final SecretKey key;
    private final Workflow flow;
    private final org.springframework.security.crypto.password.PasswordEncoder encoder =
        new org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder(12);
    LocalSession(SecretKey key,Workflow flow) {
        this.key=key;this.flow=flow;
    }
    @org.springframework.context.event.EventListener(org.springframework.boot.context.event.ApplicationReadyEvent.class)
    void bootstrap(){
        String initial=System.getenv("MDM_ADMIN_PASSWORD");
        if(initial!=null&&initial.length()>=12&&initial.getBytes(java.nio.charset.StandardCharsets.UTF_8).length<=72)
            flow.jdbc().update("UPDATE tbst_person SET hash_value=? WHERE login='admin' AND hash_value IS NULL",encoder.encode(initial));
    }
    @GetMapping("/api/v1/mode")
    Object mode(){return WordApi.ok(flow.localMode());}
    record Account(String login,String password,String role,String name,String department){}
    @PostMapping("/api/v1/settings/users")
    @org.springframework.transaction.annotation.Transactional
    Object create(java.security.Principal user,@RequestBody Account a){
        flow.require(user,"admin");
        WordApi.check(WordApi.trim(a.login).matches("[A-Za-z0-9_.-]{2,64}")&&a.password!=null&&a.password.length()>=12&&a.password.getBytes(java.nio.charset.StandardCharsets.UTF_8).length<=72&&
          Set.of("writer","reviewer","inspector","admin").contains(a.role)&&!WordApi.trim(a.name).isEmpty()&&a.name.length()<=64&&WordApi.trim(a.department).length()<=64,"계정, 이름, 부서와 비밀번호(12자 이상·72바이트 이내)를 확인하세요.");
        return WordApi.ok(flow.jdbc().update("INSERT INTO tbst_person VALUES(?,?,?,?,?)",a.login,a.name,WordApi.trim(a.department),a.role,encoder.encode(a.password)));
    }
    @PostMapping("/api/v1/login")
    Object login(@RequestBody Account a)throws Exception{
        var hash=flow.jdbc().queryForList("SELECT hash_value FROM tbst_person WHERE login=? AND hash_value IS NOT NULL",String.class,a.login);
        if(hash.isEmpty()||a.password==null||!encoder.matches(a.password,hash.getFirst()))throw new WordApi.Invalid(401,"AUTH0001","계정 또는 비밀번호를 확인하세요.");
        return token(a.login);
    }

    @PostMapping("/api/v1/local/session")
    Map<String,Object> session(@RequestHeader("X-MDM-Local") String role) throws Exception {
        if(!flow.localMode()||!Set.of("writer","reviewer","inspector","alternate","admin").contains(role))
            throw new WordApi.Invalid(403,"AUTH0002","개발 환경 전용 기능입니다.");
        return token(role);
    }
    Map<String,Object> token(String role)throws Exception{
        var claims = new JWTClaimsSet.Builder().subject(role)
            .expirationTime(Date.from(Instant.now().plusSeconds(28800))).build();
        var token = new SignedJWT(new JWSHeader(JWSAlgorithm.HS256),claims);
        token.sign(new MACSigner(key));
        return Map.of("success",true,"data",token.serialize());
    }
}
