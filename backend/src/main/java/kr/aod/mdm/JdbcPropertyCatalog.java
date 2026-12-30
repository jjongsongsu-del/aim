package kr.aod.mdm;

import java.sql.DriverPropertyInfo;
import java.sql.SQLException;
import java.util.*;
import java.util.concurrent.*;
import java.util.regex.Pattern;
import kr.aod.mdm.JdbcLibraries.Definition;
import static kr.aod.mdm.WordApi.trim;

final class JdbcPropertyCatalog {
    record Property(String key,String defaultValue,String description,List<String> choices,boolean required){}
    record Result(List<Property> properties,String notice){}
    private static final Pattern NAME=Pattern.compile("[A-Za-z][A-Za-z0-9_.-]{0,63}");
    private static final Pattern RESTRICTED=Pattern.compile(
        "password|passwd|pwd|secret|token|credential|user|url|host|port|factory|class|library|plugin|init|script|socket|file|path|deserial|interceptor|logger|provider|load|key",
        Pattern.CASE_INSENSITIVE);
    private static final Set<String> DEDICATED=Set.of("database","databasename","dbname","pgdbname","servername",
        "servicename","sid","workstationid","accesskey","wallet_location","oracle.net.wallet_location");
    // A third-party driver may block while reporting its metadata. Bound concurrency and wait time.
    private static final ExecutorService LOOKUPS=new ThreadPoolExecutor(0,3,30,TimeUnit.SECONDS,
        new SynchronousQueue<>(),Thread.ofPlatform().daemon().name("jdbc-property-info-",0).factory());

    static boolean allowed(String name){
        return name!=null&&NAME.matcher(name).matches()&&
            (!RESTRICTED.matcher(name).find()||JdbcAddress.OPTIONS.contains(name.toLowerCase(Locale.ROOT)));
    }

    static Result lookup(JdbcLibraries libraries,Definition driver){
        if(!Set.of("내장","설치됨").contains(libraries.state(driver)))
            return new Result(List.of(),"드라이버 라이브러리를 설치하면 지원 속성을 조회할 수 있습니다.");
        Future<List<Property>> future;
        try{
            future=LOOKUPS.submit(()->read(libraries,driver));
        }catch(RejectedExecutionException busy){
            return new Result(List.of(),"다른 드라이버 속성을 조회 중입니다. 잠시 후 다시 시도하세요.");
        }
        try{
            var items=future.get(5,TimeUnit.SECONDS);
            return items.isEmpty()?reference(driver.className()):new Result(items,"");
        }catch(TimeoutException timeout){
            future.cancel(true);
            return new Result(List.of(),"드라이버 속성 조회 시간이 초과되었습니다.");
        }catch(InterruptedException interrupted){
            future.cancel(true);
            Thread.currentThread().interrupt();
            return new Result(List.of(),"속성 조회가 중단되었습니다.");
        }catch(ExecutionException failed){
            return new Result(List.of(),"속성을 조회할 수 없습니다. 드라이버 클래스와 라이브러리를 확인하세요.");
        }
    }

    // Only for drivers returning no usable metadata. These defaults are version-specific.
    private static Result reference(String className){
        String note="드라이버가 목록을 제공하지 않아 %s 기준 참고용 속성을 표시합니다. 버전과 DB 설정에 따라 기본값이 다를 수 있습니다.";
        return switch(className){
            case "org.h2.Driver"->new Result(List.of(
                new Property("LOCK_TIMEOUT","2000","잠금이 풀릴 때까지 기다릴 시간(밀리초)입니다.",List.of(),false),
                new Property("QUERY_TIMEOUT","0","쿼리 실행 제한 시간(밀리초)입니다. 0이면 제한하지 않습니다.",List.of(),false),
                new Property("SCHEMA","PUBLIC","연결 시 사용할 기본 스키마입니다.",List.of(),false)
            ),note.formatted("H2 2.4.240"));
            case "com.tmax.tibero.jdbc.TbDriver"->new Result(List.of(
                new Property("login_timeout","0","로그인 응답을 기다릴 최대 시간입니다.",List.of(),false),
                new Property("read_timeout","0","서버 응답을 읽을 때 대기할 최대 시간입니다.",List.of(),false)
            ),note.formatted("Tibero JDBC 7.2.5 DataSource"));
            default->new Result(List.of(),"드라이버가 추가 가능한 속성 목록을 제공하지 않습니다.");
        };
    }

    private static List<Property> read(JdbcLibraries libraries,Definition d)throws SQLException{
        // Supply a sample address only. Never pass the editor's endpoint, credentials or overrides.
        String url=JdbcAddress.addressTemplate(JdbcAddress.template(d))
            .replace("{host}","db.invalid").replace("{port}",Integer.toString(d.port()>0?d.port():1))
            .replace("{database}","aim").replace("{server}","aim").replace("{scheme}","https").replace("{sqlDialect}","tree");
        DriverPropertyInfo[] fields=libraries.driver(d).getPropertyInfo(url,new Properties());
        if(fields==null)return List.of();
        var items=new TreeMap<String,Property>(String.CASE_INSENSITIVE_ORDER);
        for(var field:fields){
            if(field==null||!allowed(field.name))continue;
            String key=field.name.toLowerCase(Locale.ROOT);
            if(DEDICATED.contains(key)||key.contains("wallet")||key.contains("keystore")||key.contains("truststore"))continue;
            String value=field.value;
            if(value!=null&&(value.length()>500||value.contains("db.invalid")))value=null;
            var choices=field.choices==null?List.<String>of():Arrays.stream(field.choices)
                .filter(s->s!=null&&s.length()<=500).distinct().toList();
            String description=trim(field.description).replace("[CR]"," ").replaceAll("\\{@code ([^}]+)}","$1");
            String hint=hint(key);
            if(!hint.isBlank())description=description.isBlank()?hint:hint+"\n"+description;
            items.putIfAbsent(field.name,new Property(field.name,value,description,choices,field.required));
        }
        return List.copyOf(items.values());
    }

    // Supplement common fields only when the selected driver actually advertises them.
    private static String hint(String key){
        return switch(key){
            case "applicationname"->"DB 세션에 표시할 애플리케이션 이름입니다.";
            case "currentschema"->"연결 후 사용할 기본 스키마를 지정합니다.";
            case "connecttimeout","oracle.net.connect_timeout"->"서버 연결을 시도할 때 대기할 최대 시간입니다.";
            case "sockettimeout","oracle.jdbc.readtimeout"->"서버 응답을 읽을 때 대기할 최대 시간입니다.";
            case "querytimeout"->"쿼리 실행을 기다릴 최대 시간입니다.";
            case "sslmode"->"SSL 연결과 서버 인증서 검증 방식을 선택합니다.";
            case "tcpkeepalive","oracle.net.keepalive"->"유휴 TCP 연결의 상태를 주기적으로 확인합니다.";
            case "encrypt","usessl"->"DB와 통신할 때 암호화를 사용할지 지정합니다.";
            case "characterencoding"->"연결에 사용할 문자 인코딩입니다.";
            case "defaultrowprefetch","oracle.jdbc.defaultrowprefetch"->"조회 결과를 한 번에 미리 가져올 기본 행 수입니다.";
            case "oracle.jdbc.timezoneasregion"->"세션 시간대를 지역 이름으로 전달할지 지정합니다.";
            case "oracle.jdbc.fanenabled"->"Oracle의 고속 애플리케이션 알림(FAN)을 사용합니다.";
            default->"";
        };
    }
}
