package kr.aod.mdm;

import java.io.*;
import java.net.*;
import java.net.http.*;
import java.nio.file.*;
import java.sql.*;
import java.time.Duration;
import java.util.*;
import java.util.jar.JarFile;
import org.springframework.stereotype.Component;
import static kr.aod.mdm.WordApi.*;

@Component
class JdbcLibraries {
    private final Path directory=Path.of(System.getenv().getOrDefault("MDM_JDBC_DIR",".local/aim-jdbc")).toAbsolutePath().normalize();
    private final Map<List<String>,URLClassLoader> loaders=new HashMap<>();
    private static final long LIMIT=150L*1024*1024;
    record Definition(String id,String name,String vendor,String className,String template,int port,
                      String artifacts,String site,String jars,boolean preset,long revision,int uses,String category,Boolean autoLibraries){}
    record Library(String file,String url){}
    List<String> files(){
        if(!Files.isDirectory(directory))return List.of();
        try(var stream=Files.list(directory)){
            return stream.filter(p->Files.isRegularFile(p,LinkOption.NOFOLLOW_LINKS)).map(p->p.getFileName().toString())
                .filter(this::safe).sorted().toList();
        }catch(IOException ex){throw new Invalid(400,"JDBC","드라이버 폴더의 읽기 권한을 확인하세요.");}
    }
    private boolean safe(String name){
        return name!=null&&name.length()<=180&&name.matches("[a-zA-Z0-9_][a-zA-Z0-9._+-]*[.]jar")&&!name.contains("..")
            &&!name.matches("(?i)(con|prn|aux|nul|com[0-9]|lpt[0-9])[.].*");
    }
    private Path path(String file){
        check(safe(file),"JAR 파일명을 확인하세요.");
        return directory.resolve(file);
    }
    private boolean installed(String file){return Files.isRegularFile(path(file),LinkOption.NOFOLLOW_LINKS);}
    // Only immutable catalog coordinates can trigger a server-side download.
    List<Library> libraries(Definition d){
        if(!d.preset||d.artifacts.isBlank())return List.of();
        var result=new ArrayList<Library>();
        for(String coordinate:d.artifacts.split(",")){
            if(!coordinate.matches("[A-Za-z0-9_.-]+:[A-Za-z0-9_.-]+:(?:[A-Za-z0-9_-]+:)?[0-9][a-zA-Z0-9._+-]*")||coordinate.contains(".."))return List.of();
            String[] parts=coordinate.split(":");
            String version=parts[parts.length-1];
            String jar=parts[1]+"-"+version+(parts.length==4?"-"+parts[2]:"")+".jar";
            if(!safe(jar))return List.of();
            result.add(new Library(jar,"https://repo.maven.apache.org/maven2/"+parts[0].replace('.','/')+"/"+parts[1]+"/"+version+"/"+jar));
        }
        return result;
    }
    private List<String> selected(Definition d){
        if(!d.jars.isBlank())return List.of(d.jars.split(","));
        if(bundled(d)||!Boolean.TRUE.equals(d.autoLibraries))return List.of();
        return libraries(d).stream().map(Library::file).toList();
    }
    private boolean bundled(Definition d){
        return d.id.equals("aim-mongo")||getClass().getClassLoader().getResource(d.className.replace('.','/')+".class")!=null;
    }
    List<String> linked(Definition d){
        if(!d.jars.isBlank())return selected(d);
        return selected(d).stream().filter(this::installed).toList();
    }
    String state(Definition d){
        var files=selected(d);
        if(files.isEmpty())return bundled(d)?"내장":"파일 필요";
        if(!files.stream().allMatch(this::installed))return d.jars.isBlank()?"다운로드 필요":"파일 필요";
        return "설치됨";
    }
    synchronized void download(Definition d){
        var libs=libraries(d);
        check(!libs.isEmpty(),"버전이 지정된 Maven 라이브러리가 없습니다.");
        var client=HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();
        try(client){
            Files.createDirectories(directory);
            for(var lib:libs){
                if(installed(lib.file))continue;
                var temp=Files.createTempFile(directory,"fetch-",".part");
                try{
                    var request=HttpRequest.newBuilder(URI.create(lib.url)).timeout(Duration.ofSeconds(90)).build();
                    var response=client.send(request,HttpResponse.BodyHandlers.ofInputStream());
                    try(var in=response.body();var out=Files.newOutputStream(temp)){
                        check(response.statusCode()==200,"Maven Central에서 "+lib.file+" 다운로드 실패 (HTTP "+response.statusCode()+")");
                        byte[] buf=new byte[32768];long size=0;
                        for(int n;(n=in.read(buf))!=-1;){
                            size+=n;check(size<=LIMIT,"JAR이 150MB를 초과합니다.");
                            out.write(buf,0,n);
                        }
                    }
                    try(var jar=new JarFile(temp.toFile())){check(jar.size()>0,"유효한 JAR이 아닙니다.");}
                    Files.move(temp,path(lib.file));
                }finally{Files.deleteIfExists(temp);}
            }
        }catch(InterruptedException e){Thread.currentThread().interrupt();throw new Invalid(400,"JDBC","다운로드가 중단되었습니다.");}
        catch(IOException e){throw new Invalid(400,"JDBC","Maven Central 연결과 서버 드라이버 폴더 쓰기 권한을 확인하세요.");}
    }
    Path file(String name){
        check(installed(name),"등록된 JAR 파일을 선택하세요.");
        return path(name);
    }
    record Upload(String file,String sha256,boolean installed){}
    private static java.security.MessageDigest digest(){
        try{return java.security.MessageDigest.getInstance("SHA-256");}
        catch(java.security.NoSuchAlgorithmException ex){throw new IllegalStateException(ex);}
    }
    // Upload only publishes the file. Class discovery reads metadata without running the driver.
    synchronized Upload upload(String name,InputStream input) throws IOException{
        Path dest=path(name);
        Files.createDirectories(directory);
        Path tmp=Files.createTempFile(directory,"upload-",".part");
        try{
            var digest=digest();
            try(var out=Files.newOutputStream(tmp)){
                byte[] buf=new byte[32768];long size=0;
                for(int n;(n=input.read(buf))!=-1;){
                    size+=n;check(size<=LIMIT,"JAR이 150MB를 초과합니다.");
                    digest.update(buf,0,n);
                    out.write(buf,0,n);
                }
            }
            String sha=HexFormat.of().formatHex(digest.digest());
            try(var jar=new JarFile(tmp.toFile(),false)){
                var entries=jar.versionedStream().iterator();
                boolean valid=false;
                while(entries.hasNext()){
                    var e=entries.next();
                    if(e.isDirectory()||!e.getName().endsWith(".class")||e.getName().equals("module-info.class"))continue;
                    try(var data=new DataInputStream(jar.getInputStream(e))){
                        check(data.readInt()==0xCAFEBABE,"올바른 Java 클래스 파일이 아닙니다.");
                    }
                    valid=true;
                    break;
                }
                check(valid,"Java 클래스가 포함된 JAR을 선택하세요.");
            }catch(IOException ex){throw new Invalid(400,"JDBC","유효한 JAR 파일이 아닙니다.");}
            if(installed(name)){
                check(Files.mismatch(tmp,dest)==-1,"이미 같은 이름의 다른 파일이 있습니다. 버전을 구분해 등록하세요.");
                return new Upload(name,sha,true);
            }
            Files.move(tmp,dest);
            return new Upload(name,sha,true);
        }finally{Files.deleteIfExists(tmp);}
    }
    private synchronized ClassLoader loader(List<String> files) throws IOException{
        if(files.isEmpty())return getClass().getClassLoader();
        if(!loaders.containsKey(files)){
            var urls=new URL[files.size()];
            for(int i=0;i<urls.length;i++){
                check(installed(files.get(i)),"설치되지 않은 JAR입니다. "+files.get(i));
                urls[i]=path(files.get(i)).toUri().toURL();
            }
            loaders.put(files,new URLClassLoader(urls,ClassLoader.getPlatformClassLoader()));
        }
        return loaders.get(files);
    }
    Driver driver(Definition d){
        try{
            return Class.forName(d.className,false,loader(selected(d))).asSubclass(Driver.class).getConstructor().newInstance();
        }catch(ReflectiveOperationException|IOException|LinkageError|ClassCastException e){
            throw new Invalid(400,"JDBC","JDBC 클래스와 필수 라이브러리를 확인하세요. "+d.className);
        }
    }
}
