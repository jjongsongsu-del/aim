package kr.aod.mdm;

import java.util.*;
import org.apache.poi.ss.usermodel.*;
import org.springframework.web.multipart.MultipartFile;
import static kr.aod.mdm.WordApi.*;

final class QualityWorkbook {
    static String header(String value){
        return switch(trim(value).replaceAll("\\s","").replace("*","").replace("(필수)","")){
            case "영문약어","약어"->"영문약어명";
            case "데이터길이"->"길이";
            case "소수점길이"->"소수점";
            case "도메인그룹","도메인그룹명"->"그룹";
            case "구성단어(쉼표)"->"구성단어";
            case "코드테이블"->"테이블";
            case "분류어","허용분류어"->"분류어목록";
            case "자료형"->"데이터타입";
            default->trim(value).replaceAll("\\s","").replace("*","").replace("(필수)","");
        };
    }
    static String kind(Collection<String> headers){
        if(headers.contains("용어명"))return "TERM";
        if(headers.contains("단어명"))return "WORD";
        if(headers.contains("코드명")||headers.contains("도메인명")&&headers.contains("코드구분"))return "CODE";
        if(headers.contains("도메인명"))return "DOMAIN";
        return "";
    }
    static List<StandardAudit.Row> read(List<MultipartFile> files,String div,String label){
        check(files!=null&&!files.isEmpty()&&files.size()<=10&&files.stream().mapToLong(MultipartFile::getSize).sum()<=10485760,
            "엑셀 파일은 합계 10MB 이하, 최대 10개까지 선택하세요.");
        var result=new ArrayList<StandardAudit.Row>();
        var fmt=new DataFormatter(Locale.ROOT);
        for(var file:files){
            String fileName=trim(file.getOriginalFilename()).replaceAll("^.*[\\\\/]","");
            check(fileName.toLowerCase(Locale.ROOT).matches(".+[.]xlsx?"),"xls 또는 xlsx 파일을 선택하세요.");
            int before=result.size();
            try(var in=file.getInputStream();var book=WorkbookFactory.create(in)){
                for(Sheet sheet:book){
                    if(sheet.getPhysicalNumberOfRows()==0||"작성 안내".equals(sheet.getSheetName()))continue;
                    var first=sheet.getRow(sheet.getFirstRowNum());
                    String loc=fileName+" · "+sheet.getSheetName();
                    check(first!=null&&first.getLastCellNum()<=128,loc+" 머리글은 128열 이내로 작성하세요.");
                    var columns=new LinkedHashMap<Integer,String>();
                    for(var cell:first){
                        String key=header(fmt.formatCellValue(cell));
                        if(key.isEmpty())continue;
                        check(!columns.containsValue(key),loc+" 중복된 열 · "+key);
                        columns.put(cell.getColumnIndex(),key);
                    }
                    String kind=kind(columns.values());
                    if(kind.equals("WORD")&&columns.containsValue("분류어목록")){
                        check(!columns.containsValue("분류어여부"),loc+" 중복된 열 · 분류어 여부");
                        columns.replaceAll((i,key)->key.equals("분류어목록")?"분류어여부":key);
                    }
                    check(!kind.isEmpty(),loc+" 첫 행에 단어명, 용어명, 도메인명 또는 코드명 열이 필요합니다.");
                    for(var row:sheet){
                        if(row.getRowNum()==first.getRowNum())continue;
                        var values=new HashMap<String,String>();
                        String at=loc+" · "+(row.getRowNum()+1)+"행";
                        for(var cell:row){
                            String key=columns.get(cell.getColumnIndex());
                            check(cell.getCellType()!=CellType.FORMULA,at+" 수식은 값으로 변환하세요.");
                            String value=fmt.formatCellValue(cell).strip();
                            if(value.isEmpty())continue;
                            check(key!=null,at+" 머리글이 없는 열에 값이 있습니다.");
                            check(value.length()<=8000,at+" 한 셀은 8,000자 이내로 입력하세요.");
                            values.put(key,value);
                        }
                        if(values.isEmpty())continue;
                        String code=values.getOrDefault("표준구분","");
                        check(code.isBlank()||code.equals(div)||code.equals(label),at+" 선택한 표준구분과 일치하지 않습니다.");
                        check(result.size()<10000,"한 번에 최대 10,000행까지 점검합니다.");
                        result.add(new StandardAudit.Row(kind,at,values));
                    }
                }
                check(result.size()>before,fileName+"에 점검할 데이터가 없습니다.");
            }catch(Invalid e){throw e;}
            catch(Exception e){throw new Invalid(400,"EXCEL",fileName+" 파일을 열 수 없습니다. 엑셀 양식을 확인하세요.");}
        }
        return result;
    }
}
