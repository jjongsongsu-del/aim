package kr.aod.mdm;

import java.util.*;
import java.util.function.Consumer;
import org.apache.poi.ss.usermodel.*;
import org.springframework.web.multipart.MultipartFile;
import static kr.aod.mdm.WordApi.*;

final class DefinitionImport {
    static final List<String> HEADERS=List.of("시스템명","DB명","스키마명","오너명","테이블영문명","테이블한글명",
        "컬럼영문명","컬럼한글명","데이터타입","길이","소수점","PK","순번");
    static final List<Integer> REQUIRED=List.of(0,1,2,4,6,8);
    private final Consumer<String[]> sink;
    private int[] order;
    private int count;
    DefinitionImport(Consumer<String[]> sink){this.sink=sink;}

    private String header(String s){
        String v=trim(s).replaceAll("[\\s*\\uFEFF]","").replace("(필수)","").toUpperCase(Locale.ROOT);
        return switch(v){
            case "데이터베이스명" -> "DB명";
            case "데이터길이" -> "길이";
            case "소수점길이" -> "소수점";
            case "PK여부" -> "PK";
            case "컬럼순번" -> "순번";
            default -> v;
        };
    }
    private void accept(List<String> cells,String at,boolean file){
        if(cells.stream().allMatch(String::isBlank))return;
        if(order==null){
            var names=cells.stream().map(this::header).toList();
            boolean hasHeader=names.contains("컬럼영문명")||names.contains("테이블영문명")||names.contains("시스템명");
            order=new int[HEADERS.size()];
            for(int i=0;i<order.length;i++){
                String key=HEADERS.get(i);
                order[i]=hasHeader?names.indexOf(key):i;
                check(!hasHeader||names.lastIndexOf(key)==order[i],at+" · 중복 머리글 "+key);
                check(!file&&!hasHeader||!REQUIRED.contains(i)||names.contains(key),at+" · "+key+" 머리글이 필요합니다.");
            }
            if(hasHeader)return;
            check(cells.size()<=order.length,at+" · 양식 순서대로 13열 이내로 붙여넣으세요.");
        }
        String[] row=new String[order.length];
        for(int i=0;i<row.length;i++){
            int col=order[i];
            row[i]=col<0||col>=cells.size()?"":cells.get(col).strip();
            check(row[i].length()<=4000&&!row[i].contains("\0"),at+" · "+HEADERS.get(i)+" 값을 확인하세요.");
            if(REQUIRED.contains(i))check(!row[i].isEmpty(),at+" · "+HEADERS.get(i)+"을(를) 입력하세요.");
        }
        row[8]=row[8].toUpperCase(Locale.ROOT);
        for(int i:new int[]{9,10,12}){
            if(row[i].isEmpty())continue;
            check(row[i].matches(i==10?"-?[0-9]{1,10}":"[0-9]{1,10}"),at+" · "+HEADERS.get(i)+"은 정수로 입력하세요.");
            row[i]=Long.toString(Long.parseLong(row[i]));
            check(i!=12||!row[i].equals("0"),at+" · 순번은 1 이상입니다.");
        }
        row[11]=switch(row[11].toUpperCase(Locale.ROOT)){
            case "Y","YES","예","1","PK","O","TRUE" -> "Y";
            case "N","NO","아니오","아니요","0","X","FALSE","" -> "N";
            default -> throw new Invalid(400,"GEN_PK",at+" · PK는 Y 또는 N으로 입력하세요.");
        };
        check(++count<=50000,"한 번에 50,000행까지 등록할 수 있습니다.");
        sink.accept(row);
    }
    void workbook(MultipartFile file){
        check(trim(file.getOriginalFilename()).matches("(?i).*\\.xlsx?")&&file.getSize()<=10485760,"10MB 이내의 xls 또는 xlsx 파일을 선택하세요.");
        try(var in=file.getInputStream();var book=WorkbookFactory.create(in)){
            var fmt=new DataFormatter(Locale.ROOT);
            for(Sheet sheet:book){
                if(sheet.getSheetName().equals("작성 안내"))continue;
                order=null;
                for(Row r:sheet){
                    String at=sheet.getSheetName()+" · "+(r.getRowNum()+1)+"행";
                    check(r.getLastCellNum()<=128,at+" · 사용 열이 너무 많습니다.");
                    var cells=new ArrayList<String>();
                    for(int i=0;i<r.getLastCellNum();i++){
                        var cell=r.getCell(i);
                        check(cell==null||cell.getCellType()!=CellType.FORMULA,at+" · 수식은 값으로 변환하세요.");
                        cells.add(fmt.formatCellValue(cell));
                    }
                    accept(cells,at,true);
                }
            }
        }catch(Invalid e){throw e;}
        catch(Exception e){throw new Invalid(400,"GEN_FILE","컬럼정의서 파일과 양식을 확인하세요.");}
    }
    void paste(String text){
        check(text!=null&&text.length()<=10485760,"붙여넣을 데이터 크기를 줄여 주세요.");
        var cells=new ArrayList<String>();
        var value=new StringBuilder();
        boolean quoted=false;
        int line=1;
        for(int i=0;i<=text.length();i++){
            char c=i==text.length()?'\n':text.charAt(i);
            if(c=='"'&&quoted){
                if(i+1<text.length()&&text.charAt(i+1)=='"'){value.append('"');i++;}
                else quoted=false;
            }else if(c=='"'&&value.isEmpty())quoted=true;
            else if(!quoted&&(c=='\t'||c=='\r'||c=='\n')){
                check(cells.size()<128,"붙여넣기 열 수를 확인하세요.");
                cells.add(value.toString());
                value.setLength(0);
                if(c!='\t'){
                    accept(cells,(line++)+"행",false);
                    cells.clear();
                    if(c=='\r'&&i+1<text.length()&&text.charAt(i+1)=='\n')i++;
                }
            }else value.append(c);
        }
        check(!quoted,"닫히지 않은 따옴표가 있습니다.");
    }
}
