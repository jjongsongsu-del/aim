package kr.aod.mdm;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.jar.JarFile;
import org.springframework.asm.*;
import static kr.aod.mdm.WordApi.*;

// Read bytecode only. Discovery must not load, initialize or register a driver.
final class JdbcClassFinder {
    record Candidate(String className,String file,boolean provider){}
    private final Map<String,List<String>> children=new HashMap<>();
    private final Map<String,String> concrete=new HashMap<>();
    private final Set<String> providers=new HashSet<>(),seen=new HashSet<>();
    private long remaining=512L*1024*1024;
    private static final int MAX_CLASS=16*1024*1024;

    List<Candidate> find(JdbcLibraries libraries,List<String> files){
        check(files!=null&&!files.isEmpty()&&new HashSet<>(files).size()==files.size()
            &&libraries.files().containsAll(files),"서버에 등록된 JAR 파일을 중복 없이 선택하세요.");
        for(String file:files){
            try(var jar=new JarFile(libraries.file(file).toFile(),false,JarFile.OPEN_READ,JarFile.runtimeVersion())){
                var service=jar.getJarEntry("META-INF/services/java.sql.Driver");
                if(service!=null){
                    try(var in=jar.getInputStream(service)){
                        String text=new String(in.readNBytes(65536),StandardCharsets.UTF_8);
                        text.lines().map(l->l.split("#",2)[0].strip()).forEach(providers::add);
                    }
                }
                var entries=jar.versionedStream().iterator();
                while(entries.hasNext()){
                    var entry=entries.next();
                    String path=entry.getName();
                    if(!path.endsWith(".class")||path.startsWith("META-INF/")||path.equals("module-info.class"))continue;
                    String name=path.substring(0,path.length()-6);
                    if(!seen.add(name))continue; // Match class loader order when two JARs contain the same class.
                    long size=entry.getSize();
                    check(size>=0&&size<=MAX_CLASS&&size<=remaining&&seen.size()<=150000,
                        "클래스 검색 용량을 초과했습니다. 필요한 라이브러리만 연결하세요.");
                    remaining-=size;
                    try(var in=jar.getInputStream(entry)){
                        byte[] bytes=in.readNBytes((int)size);
                        if(bytes.length!=size||in.read()!=-1)throw new IOException();
                        inspect(bytes,name,file);
                    }
                }
            }catch(Invalid e){throw e;}
            catch(IOException|RuntimeException e){
                throw new Invalid(400,"JDBC",file+" 파일의 클래스 정보를 읽을 수 없습니다. JAR 및 Java 버전을 확인하세요.");
            }
        }
        var results=new ArrayList<Candidate>();
        var queue=new ArrayDeque<String>();
        var visited=new HashSet<String>();
        queue.add("java/sql/Driver");
        while(!queue.isEmpty()){
            String name=queue.removeFirst();
            if(!visited.add(name))continue;
            queue.addAll(children.getOrDefault(name,List.of()));
            String file=concrete.get(name);
            if(file!=null){
                String cls=name.replace('/','.');
                results.add(new Candidate(cls,file,providers.contains(cls)));
            }
        }
        results.sort(Comparator.comparing(Candidate::provider).reversed().thenComparing(Candidate::className));
        return results;
    }

    private void inspect(byte[] bytes,String name,String file){
        var reader=new ClassReader(bytes);
        if(!name.equals(reader.getClassName()))return;
        if(reader.getSuperName()!=null&&!"java/lang/Object".equals(reader.getSuperName()))
            children.computeIfAbsent(reader.getSuperName(),k->new ArrayList<>()).add(name);
        for(String iface:reader.getInterfaces())children.computeIfAbsent(iface,k->new ArrayList<>()).add(name);
        if((reader.getAccess()&(Opcodes.ACC_PUBLIC|Opcodes.ACC_ABSTRACT|Opcodes.ACC_INTERFACE))!=Opcodes.ACC_PUBLIC)return;
        // JdbcLibraries.driver requires a public no-argument constructor.
        reader.accept(new ClassVisitor(Opcodes.ASM9){
            @Override public MethodVisitor visitMethod(int access,String method,String descriptor,String signature,String[] exceptions){
                if("<init>".equals(method)&&"()V".equals(descriptor)&&(access&Opcodes.ACC_PUBLIC)!=0)
                    concrete.put(name,file);
                return null;
            }
        },ClassReader.SKIP_CODE|ClassReader.SKIP_DEBUG|ClassReader.SKIP_FRAMES);
    }
}
