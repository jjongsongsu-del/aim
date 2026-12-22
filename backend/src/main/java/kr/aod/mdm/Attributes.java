package kr.aod.mdm;

import java.util.*;
import tools.jackson.databind.json.JsonMapper;

public class Attributes {
    private static final JsonMapper JSON=JsonMapper.builder()
        .disable(tools.jackson.databind.DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES).build();
    static Attributes parse(String raw){return JSON.readValue(raw,Attributes.class);}
    String json(){return JSON.writeValueAsString(this);}
    public String parentId="",domainId="",groupNm="",dataType="",infoType="",storage="",display="",unit="",
        minimum="",maximum="",category="",codeType="",systemNm="",dbNm="",tableNm="";
    public int length,scale;
    public boolean synonym,restrictClass,autoTerm,personal,encrypt,visible,mask;
    public List<String> parts=new ArrayList<>(), classifiers=new ArrayList<>(), sources=new ArrayList<>();
    public record CodeSource(String tableNm,String columnNm,String codeId,String systemNm,String dbNm){}
    public List<CodeSource> codeSources=new ArrayList<>();
    public List<Value> values=new ArrayList<>();
    public List<Usage> usages=new ArrayList<>();
    public Map<String,String> custom=new LinkedHashMap<>();
    public Map<String,String> autoTermCustom=new LinkedHashMap<>();
    public record Usage(String system,String model,String entity,String attribute,String db,String table_name,String column_name,String subject,String physicalModel,String dataType){}
    public record Value(String value,String name,int position,String description,String start,String end,String parent){}
    public String format(String name){
        String type=switch(dataType){
            case "VARCHAR"->"VC";case "CHAR"->"C";case "NUMBER","NUMERIC"->"N";
            case "DATE"->"DT";case "DATETIME"->"DTM";default->"";
        };
        return name+" "+type+length+(scale>0?","+scale:"");
    }
    Set<String> references(String kind){
        var ids=new HashSet<String>();
        switch(kind){
            case "FORBIDDEN","SYNONYM"->ids.add(parentId);
            case "TERM"->{ids.add(domainId);ids.addAll(parts);}
            case "DOMAIN","CODE"->{ids.addAll(parts);if(restrictClass)ids.addAll(classifiers);
                if("CODE".equals(kind)&&"COMMON".equals(category)&&Set.of("REFERENCE","MERGE").contains(codeType))ids.addAll(sources);}
        }
        return ids;
    }
}
