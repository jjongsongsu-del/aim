package kr.aod.mdm;

import java.net.*;
import java.net.http.*;
import java.time.Duration;
import java.util.*;
import java.util.regex.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSenderImpl;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;
import static kr.aod.mdm.WordApi.*;

@Component
class Delivery {
    final JdbcTemplate sql;
    final JsonMapper json;
    final DeliveryConfig config;
    final HttpClient client=HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();
    Delivery(JdbcTemplate sql,JsonMapper json,DeliveryConfig config){this.sql=sql;this.json=json;this.config=config;}
    static String channel(String type){return switch(type){case "MAIL"->"메일";case "CHAT"->"메신저";default->"앱 알림";};}
    static final Pattern TAG=Pattern.compile("\\{(항목명|결과|신청자|처리자|사유|신청번호|단계명)\\}");
    static String render(String template,Map<String,String> fields){
        return TAG.matcher(template).replaceAll(m->Matcher.quoteReplacement(fields.get(m.group(1))));
    }
    static boolean loopback(String host){return "127.0.0.1".equals(host)||"localhost".equalsIgnoreCase(host);}
    void enqueue(Word w,FlowGraph.Node n,List<String> recipients,String actor,String action,String reason){
        var fields=Map.of("항목명",w.wordNm(),"결과",action,"신청자",w.applicant(),"처리자",actor,"사유",trim(reason),"신청번호",w.reqId(),"단계명",n.label());
        String subject=render(trim(n.subject()).isBlank()?"[표준관리] {항목명} · {결과}":n.subject(),fields).replaceAll("[\\r\\n]+"," ");
        String body=render(trim(n.body()).isBlank()?"{항목명} · {결과} · 처리자 {처리자}"+(trim(reason).isEmpty()?"":" · {사유}"):n.body(),fields);
        for(var recipient:recipients){
            boolean app=n.type().equals("NOTICE");
            int added=sql.update("""
                INSERT INTO mdm_delivery(req_id,node_id,step_nm,channel,recipient,subject,body,status,sent_at)
                VALUES(?::uuid,?,?,?,?,?,?,?,CASE WHEN ? THEN now() END) ON CONFLICT DO NOTHING
                """,w.reqId(),n.id(),n.label(),n.type(),recipient,subject,body,app?"SENT":"QUEUED",app);
            if(app&&added==1)sql.update("INSERT INTO tbst_notice(req_id,recipient,message) VALUES(?::uuid,?,?)",
                w.reqId(),recipient,trim(n.subject()).isEmpty()?body:subject+" · "+body);
        }
    }
    void sendMail(DeliveryConfig.Values cfg,String address,String subject,String body){
        JavaMailSenderImpl sender=new JavaMailSenderImpl();
        String host=cfg.host();
        sender.setHost(host);sender.setPort(cfg.port());
        sender.setDefaultEncoding("UTF-8");
        var props=sender.getJavaMailProperties();
        for(var k:List.of("connectiontimeout","timeout","writetimeout"))props.setProperty("mail.smtp."+k,"8000");
        if(!loopback(host)){
            props.setProperty("mail.smtp.ssl.checkserveridentity","true");
            if(sender.getPort()==465)props.setProperty("mail.smtp.ssl.enable","true");
            else{
                props.setProperty("mail.smtp.starttls.enable","true");
                props.setProperty("mail.smtp.starttls.required","true");
            }
        }
        if(!cfg.user().isEmpty()){
            sender.setUsername(cfg.user());sender.setPassword(cfg.password());
            props.setProperty("mail.smtp.auth","true");
        }
        var msg=new SimpleMailMessage();
        msg.setFrom(cfg.from());msg.setTo(address);msg.setSubject(subject);msg.setText(body);
        sender.send(msg);
    }
    record Job(UUID id,String channel,String recipient,String subject,String body,int tries){}
    void dispatch(Job job)throws Exception{
        var dest=sql.queryForMap("SELECT email,messenger FROM mdm_contact WHERE login=?",job.recipient);
        String address=trim((String)dest.get(job.channel.equals("MAIL")?"email":"messenger"));
        var cfg=config.active(job.channel);
        if(cfg==null||address.isBlank()){
            sql.update("UPDATE mdm_delivery SET status='WAITING',error=? WHERE id=? AND status='SENDING' AND tries=?",
                cfg!=null?"수신자 연락처 미등록":"발송 중지 또는 서버 설정 확인 필요",job.id,job.tries);
            return;
        }
        if(job.channel.equals("MAIL"))sendMail(cfg,address,job.subject,job.body);
        else{
            var payload=Map.of("deliveryId",job.id,"recipient",address,"title",job.subject,"text",job.body);
            var request=HttpRequest.newBuilder(URI.create(cfg.webhook())).timeout(Duration.ofSeconds(8))
                .header("Content-Type","application/json").header("Idempotency-Key",job.id.toString())
                .POST(HttpRequest.BodyPublishers.ofString(json.writeValueAsString(payload)));
            if(!cfg.token().isEmpty())request.header("Authorization","Bearer "+cfg.token());
            var response=client.send(request.build(),HttpResponse.BodyHandlers.discarding());
            if(response.statusCode()/100!=2)throw new java.io.IOException();
        }
        sql.update("UPDATE mdm_delivery SET status='SENT',sent_at=now(),error=null WHERE id=? AND status='SENDING' AND tries=?",job.id,job.tries);
    }
    @Scheduled(fixedDelay=2000)
    public void drain(){
        for(int i=0;i<12;i++){
            var jobs=sql.query("""
                UPDATE mdm_delivery SET status='SENDING',tries=tries+1,next_at=now()+interval '5 minutes'
                WHERE id=(SELECT id FROM mdm_delivery WHERE status IN ('QUEUED','SENDING') AND next_at<=now()
                    ORDER BY next_at,created_at LIMIT 1 FOR UPDATE SKIP LOCKED)
                RETURNING id,channel,recipient,subject,body,tries
                """,(r,n)->new Job(r.getObject(1,UUID.class),r.getString(2),r.getString(3),r.getString(4),r.getString(5),r.getInt(6)));
            if(jobs.isEmpty())return;
            var job=jobs.getFirst();
            try{dispatch(job);}
            catch(Exception ex){
                sql.update("""
                    UPDATE mdm_delivery SET status=CASE WHEN tries>=3 THEN 'FAILED' ELSE 'QUEUED' END,
                      error='서버 응답 또는 인증 설정 확인 필요',next_at=now()+tries*interval '30 seconds'
                    WHERE id=? AND status='SENDING' AND tries=?
                    """,job.id,job.tries);
                if(ex instanceof InterruptedException){Thread.currentThread().interrupt();return;}
            }
        }
    }
}
