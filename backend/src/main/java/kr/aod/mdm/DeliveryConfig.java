package kr.aod.mdm;

import java.net.URI;
import java.nio.file.*;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.*;
import javax.crypto.Cipher;
import javax.crypto.spec.*;
import org.springframework.core.env.Environment;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;
import static kr.aod.mdm.WordApi.*;

@Component
class DeliveryConfig {
    private final JdbcTemplate sql;
    private final JsonMapper json;
    private final Environment env;
    DeliveryConfig(JdbcTemplate sql,JsonMapper json,Environment env){this.sql=sql;this.json=json;this.env=env;}
    record Input(String mode,Integer rev,String host,Integer port,String from,String user,String password,String webhook,String token,Boolean clearToken){}
    record Values(String host,int port,String from,String user,String password,String webhook,String token){}
    record Row(String mode,int rev,String payload){}
    record Summary(String mode,int rev,boolean ready,String host,int port,String from,String user,String domain,boolean hasSecret,boolean locked){}
    private static final Values EMPTY=new Values("",587,"","","","","");
    private String setting(String key){return trim(env.getProperty(key));}
    private boolean local(){return env.matchesProfiles("local");}
    private Row row(String channel){
        check("MAIL".equals(channel)||"CHAT".equals(channel),"채널을 확인하세요.");
        return sql.queryForObject("SELECT mode,rev,payload FROM mdm_delivery_config WHERE channel=?",
            (r,i)->new Row(r.getString(1),r.getInt(2),r.getString(3)),channel);
    }
    private synchronized byte[] key(boolean create)throws Exception{
        String encoded=setting("MDM_DELIVERY_KEY");
        if(encoded.isEmpty()&&local()){
            Path path=Path.of(".local","delivery.key");
            if(create&&Files.notExists(path)){
                Files.createDirectories(path.getParent());
                byte[] raw=new byte[32];
                new SecureRandom().nextBytes(raw);
                Files.write(path,raw,StandardOpenOption.CREATE_NEW);
            }
            return Files.readAllBytes(path);
        }
        return Base64.getDecoder().decode(encoded);
    }
    private String crypt(String channel,String value,boolean write){
        try{
            byte[] key=key(write);
            if(key.length!=32)throw new IllegalStateException();
            Cipher aes=Cipher.getInstance("AES/GCM/NoPadding");
            var spec=new SecretKeySpec(key,"AES");
            var decoder=Base64.getDecoder();
            String[] parts=write?null:value.split(":");
            if(write)aes.init(Cipher.ENCRYPT_MODE,spec);
            else aes.init(Cipher.DECRYPT_MODE,spec,new GCMParameterSpec(128,decoder.decode(parts[0])));
            aes.updateAAD(channel.getBytes(StandardCharsets.UTF_8));
            if(!write)return new String(aes.doFinal(decoder.decode(parts[1])),StandardCharsets.UTF_8);
            var encoder=Base64.getEncoder();
            return encoder.encodeToString(aes.getIV())+":"+encoder.encodeToString(aes.doFinal(value.getBytes(StandardCharsets.UTF_8)));
        }catch(Exception ex){throw new Invalid(400,"DELIVERY_KEY","서버의 발송 설정 암호화 키를 확인하세요. MDM_DELIVERY_KEY는 32바이트 Base64 값입니다.");}
    }
    private Values read(String channel,Row row){
        if(row.mode.equals("OFF"))return EMPTY;
        if(row.mode.equals("ADMIN"))return json.readValue(crypt(channel,row.payload,false),Values.class);
        if(channel.equals("CHAT"))return new Values("",587,"","","",setting("MDM_CHAT_WEBHOOK"),setting("MDM_CHAT_TOKEN"));
        String port=setting("MDM_SMTP_PORT");
        return new Values(setting("MDM_SMTP_HOST"),port.isEmpty()?587:Integer.parseInt(port),setting("MDM_SMTP_FROM"),
            setting("MDM_SMTP_USER"),env.getProperty("MDM_SMTP_PASSWORD",""),"","");
    }
    private boolean valid(String channel,Values v){
        if(channel.equals("MAIL"))return v.host.matches("[a-zA-Z0-9][a-zA-Z0-9.-]{0,252}")&&v.port>0&&v.port<=65535
            &&v.from.length()<=254&&v.from.matches("[^\\s@,;<>]+@[^\\s@,;<>]+")&&v.user.length()<=254;
        try{
            URI uri=URI.create(v.webhook);
            return uri.getHost()!=null&&uri.getUserInfo()==null&&uri.getFragment()==null&&uri.getPort()!=0&&uri.getPort()<=65535
                &&("https".equals(uri.getScheme())||"http".equals(uri.getScheme())&&local()&&Delivery.loopback(uri.getHost()));
        }catch(Exception e){return false;}
    }
    Values active(String channel){
        try{
            Values value=read(channel,row(channel));
            return valid(channel,value)?value:null;
        }catch(RuntimeException ex){return null;}
    }
    Summary summary(String channel){
        Row row=row(channel);
        Values v;
        try{v=read(channel,row);}
        catch(RuntimeException e){return new Summary(row.mode,row.rev,false,"",587,"","","",false,true);}
        boolean ready=valid(channel,v);
        return new Summary(row.mode,row.rev,ready,v.host,v.port,v.from,v.user,
            ready&&channel.equals("CHAT")?URI.create(v.webhook).getHost():"",
            !v.password.isEmpty()||!v.token.isEmpty(),false);
    }
    void save(String channel,Input in){
        Row row=row(channel);
        fresh(in.rev!=null&&row.rev==in.rev);
        check("ADMIN".equals(in.mode)||"OFF".equals(in.mode)||"ENV".equals(in.mode),"사용 방식을 선택하세요.");
        String payload=null;
        if(in.mode.equals("ADMIN")){
            Values old=row.mode.equals("ADMIN")?read(channel,row):EMPTY;
            Values v;
            if(channel.equals("MAIL")){
                check(in.port!=null,"포트를 입력하세요.");
                String host=trim(in.host),user=trim(in.user);
                String pw=user.isEmpty()?"":Objects.toString(in.password,"");
                if(!user.isEmpty()&&pw.isEmpty()&&old.host.equals(host)&&old.port==in.port&&old.user.equals(user))pw=old.password;
                check(user.isEmpty()||!pw.isEmpty(),"인증 계정 또는 서버 변경 시 비밀번호를 입력하세요.");
                check(pw.length()<=2048&&!user.matches("(?s).*[\\r\\n].*"),"인증 정보를 확인하세요.");
                v=new Values(host,in.port,trim(in.from),user,pw,"","");
                check(valid(channel,v),"SMTP 호스트, 포트(1~65535), 발신 메일 주소를 확인하세요.");
            }else{
                String url=trim(in.webhook),token=trim(in.token);
                if(url.isEmpty())url=old.webhook;
                if(Boolean.TRUE.equals(in.clearToken))token="";
                else if(token.isEmpty()){
                    check(old.token.isEmpty()||url.equals(old.webhook),"웹훅 변경 시 토큰을 다시 입력하거나 삭제하세요.");
                    token=old.token;
                }
                check(url.length()<=4096&&token.matches("[!-~]{0,2048}"),"웹훅 주소 또는 인증 토큰을 확인하세요.");
                v=new Values("",587,"","","",url,token);
                check(valid(channel,v),"HTTPS 웹훅 주소를 입력하세요.");
            }
            payload=crypt(channel,json.writeValueAsString(v),true);
        }
        fresh(sql.update("UPDATE mdm_delivery_config SET mode=?,payload=?,rev=rev+1 WHERE channel=? AND rev=?",in.mode,payload,channel,in.rev)==1);
    }
}
