package kr.aod.mdm;

import java.util.*;
import java.net.http.HttpTimeoutException;
import java.util.concurrent.atomic.AtomicInteger;
import org.springframework.http.ResponseEntity;

public class PublicContract {
    public static void main(String[] args) {
        AtomicInteger calls=new AtomicInteger();
        var api=new PublicStandardApi("test+key",req->{
            calls.incrementAndGet();
            var uri=req.uri();
            assert uri.getHost().equals("apis.data.go.kr");
            assert uri.getRawQuery().contains("serviceKey=test%2Bkey");
            assert uri.getQuery().contains("pageNo=2&numOfRows=20");
            String kind=uri.getPath().substring(uri.getPath().length()-4);
            assert uri.getQuery().contains("com"+kind+"Nm=고객");
            var item="""
            {"com%sNm":"고객","com%sEngNm":"Customer","com%sEngAbbrNm":"CUST"}
            """.formatted(kind,kind,kind);
            if(!kind.equals("Stwd"))item="["+item+"]";
            return new PublicStandardApi.Reply(200,"""
                {"response":{"header":{"resultCode":"00"},"body":{"items":{"item":%s},"totalCount":21}}}
                """.formatted(item));
        });
        for(String type:List.of("words","domains","terms")){
            var result=(Map<?,?>)api.search(type,"고객",1,20);
            assert api.search(type,"고객",1,20)==result;
            var data=(Map<?,?>)result.get("data");
            assert data.get("totalPages").equals(2);
            var item=(Map<?,?>)((List<?>)data.get("content")).getFirst();
            assert item.get("abbr").equals("CUST")&&item.get("name").equals("고객");
        }
        assert calls.get()==3;
        for(int status:List.of(502,503,504)){
            var bad=new PublicStandardApi(status==503?"":"test",req->{
                if(status==504)throw new HttpTimeoutException("timeout");
                return new PublicStandardApi.Reply(200,"bad payload");
            });
            assert ((ResponseEntity<?>)bad.search("words","금액",0,20)).getStatusCode().value()==status;
        }
        System.out.println("PASS public provider simulation, query encoding, pagination, cache, mapping, errors");
    }
}
