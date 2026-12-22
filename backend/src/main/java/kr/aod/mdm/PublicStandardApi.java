package kr.aod.mdm;

import java.net.*;
import java.net.http.*;
import java.nio.charset.StandardCharsets;
import java.time.*;
import java.util.*;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import org.springframework.web.bind.annotation.*;
import org.springframework.http.ResponseEntity;

@RestController
@RequestMapping("/api/v1/public-standard")
class PublicStandardApi {
    record Reply(int statusCode,String body){}
    interface Provider { Reply fetch(HttpRequest request)throws Exception; }
    private final Provider provider;
    private final String key;
    public PublicStandardApi(){
        var client=HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(4)).build();
        this.key=System.getenv("MDM_PUBLIC_KEY");
        this.provider=request->{
            var response=client.send(request,HttpResponse.BodyHandlers.ofString());
            return new Reply(response.statusCode(),response.body());
        };
    }
    PublicStandardApi(String key,Provider provider){this.key=key;this.provider=provider;}
    private final JsonMapper mapper=JsonMapper.builder().build();
    private final Map<String,Cached> cache=Collections.synchronizedMap(new LinkedHashMap<>());
    record Cached(long until,Object data){}
    private static String field(JsonNode item,String... names){
        for(var name:names)if(item.hasNonNull(name))return item.get(name).asString();
        return "";
    }
    private ResponseEntity<?> failure(int code,String text){
        return ResponseEntity.status(code).body(Map.of("success",false,"message",text,"errorCode",code==504?"IF0002":"IF0001"));
    }

    @GetMapping("/{type:words|domains|terms}")
    Object search(@PathVariable String type,@RequestParam String keyword,@RequestParam(defaultValue="0")int page,
                  @RequestParam(defaultValue="20")int size){

        if(key==null||key.isBlank())return failure(503,"공공데이터포털 서비스키가 설정되지 않았습니다. 직접 입력할 수 있습니다.");
        if(page<0||page>9999||size<1||size>100||keyword.length()>100)return failure(400,"검색 조건을 확인하세요.");
        String name=switch(type){case "words"->"Stwd";case "terms"->"Sttm";default->"Stdm";};
        String query="pageNo="+(page+1)+"&numOfRows="+size+"&useYn=Y&com"+name+"Nm="+URLEncoder.encode(keyword,StandardCharsets.UTF_8);
        var cached=cache.get(query);
        if(cached!=null&&cached.until>System.currentTimeMillis())return cached.data;
        try{
            URI uri=URI.create("https://apis.data.go.kr/1741000/comstd/retrieveCom"+name+"?"+query+
                "&serviceKey="+URLEncoder.encode(key,StandardCharsets.UTF_8));
            var req=HttpRequest.newBuilder(uri).timeout(Duration.ofSeconds(8)).header("Accept","application/json").GET().build();
            var result=provider.fetch(req);
            if(result.statusCode()!=200)return failure(502,"공공표준 조회에 실패했습니다.");
            var root=mapper.readTree(result.body());
            var payload=root.has("response")?root.get("response"):root;
            if(!Set.of("00","0000","0").contains(field(payload.path("header"),"resultCode")))return failure(502,"공공표준 제공기관의 응답을 확인하세요.");
            var body=payload.path("body");
            var items=body.path("items");
            if(items.has("item"))items=items.get("item");
            var out=new ArrayList<Map<String,String>>();
            for(var item:items.isObject()?List.of(items):items){
                String nm=field(item,"com"+name+"Nm","wordNm","termNm","domainNm");
                if(!nm.isBlank())out.add(Map.of("name",nm,"eng",field(item,"com"+name+"EngNm","engNm","engFullNm"),
                    "abbr",field(item,"com"+name+"EngAbbrNm","com"+name+"EngAbrvNm","engAbbrNm","engAbrvNm"),
                    "description",field(item,"com"+name+"Expln","com"+name+"Dc","wordDesc","domainDesc","termDesc","expln")));
            }
            int total=body.path("totalCount").asInt(out.size());
            Object data=WordApi.ok(Map.of("content",out,"totalElements",total,"totalPages",(total+size-1)/size));
            if(cache.size()>=128)cache.clear();
            cache.put(query,new Cached(System.currentTimeMillis()+300000,data));
            return data;
        }catch(HttpTimeoutException ex){return failure(504,"공공표준 응답 시간이 초과되었습니다.");}
        catch(Exception ex){return failure(502,"공공표준 서비스에 연결할 수 없습니다. 직접 입력을 이용하세요.");}
    }
}
