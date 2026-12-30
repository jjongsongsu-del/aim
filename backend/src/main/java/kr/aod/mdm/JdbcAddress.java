package kr.aod.mdm;

import java.util.*;
import java.util.regex.*;
import kr.aod.mdm.JdbcLibraries.Definition;
import static kr.aod.mdm.WordApi.*;

// The form, connection test and subsequent collection share this network-only URL grammar.
record JdbcAddress(String host,int port,String database,Map<String,String> parameters,String url,Map<String,String> options) {
    private static final Pattern TOKEN=Pattern.compile("\\{(\\w+)}");
    static final Set<String> OPTIONS=Set.of("sslmode","ssl","currentschema",
        "applicationname","connecttimeout","sockettimeout","logintimeout","encrypt","trustservercertificate",
        "useunicode","characterencoding","servertimezone","usessl","requiressl",
        "allowpublickeyretrieval","uselegacydatetimecode","tcpkeepalive","schema","applicationintent","timezone");

    boolean hasOption(String key){return options.containsKey(key.toLowerCase(Locale.ROOT));}

    // A literal option in a custom template is a default, not part of the address.
    // Keep structural parameters such as databaseName={database} in the pattern.
    static String addressTemplate(String template){
        boolean sqlServer=template.startsWith("jdbc:sqlserver:");
        var parts=Pattern.compile(sqlServer?";([^;=]+)=([^;]*)":"[?&]([^&=]+)=([^&]*)").matcher(template);
        while(parts.find()){
            if(OPTIONS.contains(parts.group(1).toLowerCase(Locale.ROOT))&&!parts.group(2).contains("{"))
                return template.substring(0,parts.start());
        }
        return template;
    }

    static String template(Definition d){return normalize(d.template());}
    private static String normalize(String raw){
        String t=raw.replace("[","").replace("]","").replace("{username}:{password}@","")
            .replace("{db}","{database}").replace("{service}","{database}").replace("{sid}","{database}");
        if(t.startsWith("jdbc:sqlserver://{host};"))t=t.replace("{host}","{host}:{port}");
        if(t.startsWith("jdbc:firebirdsql:"))t=t.replace("{file}","{database}");
        return t;
    }
    // Keep the driver's network protocol and endpoint placeholders. Custom options
    // must pass the same checks as options appended to a directly entered URL.
    private static String connectionTemplate(Definition d,ConnectionApi.Input in){
        String base=template(d),raw=in.template(d);
        if(raw.equals(d.template()))return base;
        check(!d.id().equals("aim-mongo")&&!raw.isBlank()&&raw.length()<=1024,
            "등록된 JDBC 드라이버의 URL 템플릿을 확인하세요.");
        String value=normalize(raw);
        if(value.equals(base))return base;
        if(!base.isEmpty()&&value.startsWith(base)&&(value.substring(base.length()).startsWith("?")
            ||value.substring(base.length()).startsWith("&")||value.substring(base.length()).startsWith(";"))){
            checkOptions(base,value.substring(base.length()));
            return value;
        }
        String endpoint="{host}:{port}";
        int pos=base.indexOf(endpoint);
        check(pos>=0&&base.startsWith("jdbc:"),"이 드라이버의 기본 URL 템플릿을 사용하세요.");
        String prefix=base.substring(0,pos);
        if(prefix.equals("jdbc:oracle:thin:@")&&value.startsWith(prefix+"//"))prefix+="//";
        check(value.startsWith(prefix+endpoint),"선택한 드라이버의 프로토콜과 {host}:{port}를 유지하세요.");
        String rest=value.substring(prefix.length()+endpoint.length());
        int options=rest.indexOf('?');
        String path=options<0?rest:rest.substring(0,options);
        check(Set.of("","/","/{database}",":{database}").contains(path),"URL 템플릿의 DB명 변수를 확인하세요.");
        if(options>=0)checkOptions(prefix,rest.substring(options));
        return value;
    }
    static JdbcAddress resolve(Definition d,ConnectionApi.Input in){
        String template=connectionTemplate(d,in);
        boolean mongo=d.id().equals("aim-mongo");
        check((mongo||template.startsWith("jdbc:"))&&template.contains("{host}")&&template.contains("{port}"),
            "호스트와 포트를 지정하는 네트워크 연결만 지원합니다.");
        String raw=trim(in.jdbcUrl());
        Map<String,String> params=in.parameters()==null?Map.of():in.parameters();
        String base=addressTemplate(template);
        boolean oracle=base.startsWith("jdbc:oracle:thin:@")&&base.endsWith("/{database}");
        if(!raw.isEmpty()){
            check(!mongo&&raw.length()<=2048,"네트워크 JDBC URL을 확인하세요.");
            template=base;
            if(oracle&&raw.startsWith("jdbc:oracle:thin:@//")&&!template.startsWith("jdbc:oracle:thin:@//"))
                template=template.replace("@","@//");
            if(oracle&&raw.matches("jdbc:oracle:thin:@[A-Za-z0-9.-]+:[0-9]+:.*"))
                template=template.replace("/{database}",":{database}");
            var address=parse(template,raw,in.port()>0?in.port():d.port());
            if(oracle&&template.endsWith(":{database}"))return new JdbcAddress(address.host,address.port,
                address.database,Map.of("oracleMode","sid"),address.url,address.options);
            return address;
        }
        Map<String,String> values=new HashMap<>();
        values.put("host",trim(in.host()));
        values.put("port",String.valueOf(in.port()));
        values.put("database",trim(in.database()));
        var extra=new HashMap<String,String>();
        for(var p:params.entrySet()){
            String k=p.getKey(),v=trim(p.getValue());
            if(k.equals("oracleMode")&&oracle){
                check(Set.of("service","sid").contains(v),"Oracle 연결 방식을 선택하세요.");
                if(v.equals("service"))continue;
                if(v.equals("sid"))template=template.replace("/{database}",":{database}");
            }else{
                check(Set.of("server","scheme","sqlDialect").contains(k)&&template.contains("{"+k+"}"),"드라이버 입력항목을 확인하세요.");
                values.put(k,v);
            }
            extra.put(k,v);
        }
        String url=TOKEN.matcher(template).replaceAll(m->Matcher.quoteReplacement(values.getOrDefault(m.group(1),"")));
        var checked=parse(addressTemplate(template),url,d.port());
        check(checked.host.equals(values.get("host"))&&checked.port==in.port()
            &&(!template.contains("{database}")||checked.database.equals(values.get("database")))
            &&extra.entrySet().containsAll(checked.parameters.entrySet())&&url.indexOf('{')<0,"연결 항목의 값을 확인하세요.");
        return new JdbcAddress(checked.host,checked.port,checked.database,Map.copyOf(extra),url,checked.options);
    }
    private static JdbcAddress parse(String template,String url,int defaultPort){
        var tokens=TOKEN.matcher(template);
        var keys=new ArrayList<String>();
        var pattern=new StringBuilder();
        int last=0;
        while(tokens.find()){
            String key=tokens.group(1);
            keys.add(key);
            String before=template.substring(last,tokens.start());
            boolean optional=key.equals("port")&&defaultPort>0&&before.endsWith(":")&&template.contains("://{host}:{port}");
            pattern.append(Pattern.quote(optional?before.substring(0,before.length()-1):before));
            pattern.append(switch(key){
                case "host" -> "([a-zA-Z0-9.-]{1,253})";
                case "port" -> optional?"(?::([0-9]{1,5}))?":"([0-9]{1,5})";
                case "database","server" -> "([a-zA-Z0-9_$.-]{1,255})";
                case "scheme" -> "(https?)";
                case "sqlDialect" -> "(tree|table)";
                default -> throw new Invalid(400,"JDBC","지원하지 않는 URL 변수입니다. "+key);
            });
            last=tokens.end();
        }
        pattern.append(Pattern.quote(template.substring(last)));
        var match=Pattern.compile(pattern.toString()).matcher(url);
        check(match.lookingAt(),"선택한 드라이버의 URL 형식과 필수 입력값을 확인하세요. "+template);
        var values=new HashMap<String,String>();
        for(int i=0;i<keys.size();i++){
            String key=keys.get(i),v=match.group(i+1);
            check(!values.containsKey(key)||Objects.equals(values.get(key),v),"중복 URL 값이 일치하지 않습니다.");
            values.put(key,v);
        }
        var options=checkOptions(template,url.substring(match.end()));
        String host=values.remove("host"),port=values.remove("port"),database=values.remove("database");
        if(port==null){
            // Make an omitted port explicit so the checked endpoint is the one used by the driver.
            int end=match.end(keys.indexOf("host")+1);
            url=url.substring(0,end)+":"+defaultPort+url.substring(end);
        }
        int resolvedPort=port==null?defaultPort:Integer.parseInt(port);
        check(resolvedPort>=1&&resolvedPort<=65535,"JDBC 포트는 1부터 65535 사이로 입력하세요.");
        return new JdbcAddress(host,resolvedPort,database==null?"default":database,
            Map.copyOf(values),url,options);
    }
    private static Map<String,String> checkOptions(String template,String suffix){
        if(suffix.isEmpty())return Map.of();
        boolean sqlServer=template.startsWith("jdbc:sqlserver:");
        check(suffix.startsWith(sqlServer?";":template.contains("?")?"&":"?"),"지원하지 않는 URL 형식입니다.");
        var options=new LinkedHashMap<String,String>();
        for(String part:suffix.substring(1).split(sqlServer?";":"&")){
            if(part.isEmpty()&&sqlServer)continue;
            String[] kv=part.split("=",2);
            String key=kv[0].toLowerCase(Locale.ROOT);
            check(kv.length==2&&OPTIONS.contains(key)&&!options.containsKey(key)&&kv[1].matches("[a-zA-Z0-9._+/-]{1,128}"),
                "URL 옵션을 확인하세요. 인증 정보는 ID와 PWD에, 기타 속성은 추가연결정보에 입력하세요.");
            options.put(key,kv[1]);
        }
        return options;
    }
}
