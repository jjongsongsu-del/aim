package kr.aod.mdm;

import java.util.*;
import java.security.Principal;
import java.io.*;
import org.apache.poi.ss.usermodel.*;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import static kr.aod.mdm.WordApi.*;

@RestController
@RequestMapping("/api/v1/bulk-apply")
class BulkApi {
    static final Map<String,List<String>> HEADERS=Map.of(
        "DOMAIN_BATCH",List.of("도메인명","영문약어명","그룹","데이터타입","길이","소수점","설명","구성단어","작업구분"),
        "CODE_BATCH",List.of("코드명","영문약어명","그룹","데이터타입","길이","코드구분","코드유형","유효값","설명","구성단어","참조코드","시스템","데이터베이스","테이블","소수점","작업구분","코드컬럼","코드ID"),
        "TERM_BATCH",List.of("용어명","영문약어명","도메인명","구성단어","설명","작업구분"),
        "WORD_BATCH",List.of("단어명","영문명","영문약어명","분류어여부","설명","작업구분"),
        "WORD",List.of("표준구분","단어명","영문명","영문약어명","분류어여부","설명"),
        "DOMAIN",List.of("표준구분","도메인명","영문약어명","그룹","데이터타입","길이","소수점","설명","구성단어(쉼표)"),
        "TERM",List.of("표준구분","용어명","영문약어명","도메인명","구성단어(쉼표)","설명"));
    private final WordApi api;
    private final WordMapper db;
    BulkApi(WordApi api,WordMapper db){this.api=api;this.db=db;}
    @ExceptionHandler(Invalid.class)
    ResponseEntity<?> error(Invalid ex){return api.error(ex);}

    @GetMapping("/template")
    ResponseEntity<byte[]> template(@RequestParam String targetTypeCd)throws IOException{
        check(HEADERS.containsKey(targetTypeCd),"지원하지 않는 표준대상입니다.");
        try(var wb=new XSSFWorkbook();var out=new ByteArrayOutputStream()){
            var sheet=wb.createSheet(targetTypeCd);
            var row=sheet.createRow(0);
            var style=wb.createCellStyle();
            var font=wb.createFont();font.setBold(true);font.setColor(IndexedColors.WHITE.getIndex());
            style.setFont(font);style.setFillForegroundColor(IndexedColors.ROYAL_BLUE.getIndex());style.setFillPattern(FillPatternType.SOLID_FOREGROUND);
            var custom=api.fields().active(targetTypeCd.replace("_BATCH",""));
            var headers=new ArrayList<>(HEADERS.get(targetTypeCd));
            for(var f:custom)headers.add(f.head());
            int col=0;for(var name:headers){
                var cell=row.createCell(col);cell.setCellValue(name);cell.setCellStyle(style);
                sheet.setColumnWidth(col++,5600);
            }
            sheet.createFreezePane(0,1);
            var guide=wb.createSheet("작성 안내");
            int n=0;
            if(targetTypeCd.endsWith("_BATCH")&&!targetTypeCd.equals("WORD_BATCH")){
                var text=wb.createCellStyle();
                text.setDataFormat(wb.createDataFormat().getFormat("@"));
                for(int i=0;i<col;i++)sheet.setDefaultColumnStyle(i,text);
                for(String note:List.of("첫 시트의 머리글 아래에 한 행씩 작성하세요. 작업구분은 신규, 변경, 폐기 또는 공란입니다.",
                    "작업구분이 비면 선택한 표준구분의 승인 이름으로 신규와 변경을 구분합니다. 폐기는 이름과 작업구분만 입력합니다.",
                    "변경 시 빈칸은 원본 값으로 채웁니다. 도메인·코드의 기존 영문약어명은 변경할 수 없습니다.",
                    "구성단어는 승인된 단어명을 쉼표로 구분합니다. 동음이의어는 단어명[약어] 형태로 구분합니다.",
                    "데이터타입은 VARCHAR, CHAR, NUMBER, NUMERIC, DATE, DATETIME 중 하나를 입력합니다.",
                    switch(targetTypeCd){
                       case "DOMAIN_BATCH"->"예시 · 수량 | QTY | 수량 | NUMBER | 12 | 0 | 수량의 표현 기준";
                       case "TERM_BATCH"->"예시 · 상태코드 | STS_CD | 상태코드 | 상태,코드 | 처리 상태 구분 (도메인명에는 승인된 코드명도 가능)";
                       default->"예시 · 진행코드 | PRG_CD | 코드 | CHAR | 1 | 공통 | 단일 | A=정상|B=중지 | 진행 여부";
                    }))guide.createRow(n++).createCell(0).setCellValue(note);
                if(targetTypeCd.equals("CODE_BATCH"))for(String note:List.of(
                    "유효값은 값=이름 또는 값=이름=상위값으로 작성하고 | 로 구분합니다. 계층 예시 A=본사|B=지사=A",
                    "참조·통합은 참조코드에 승인 코드명을 쉼표로 구분합니다. 개별은 테이블, 코드컬럼, 코드ID를 입력합니다. 여러 건은 각 열을 | 로 구분합니다.",
                    "유효값 입력은 전체 목록 교체입니다. 생략하면 기존 목록이 유지됩니다."))
                    guide.createRow(n++).createCell(0).setCellValue(note);
            }else if(targetTypeCd.equals("WORD_BATCH")){
                for(String note:List.of("첫 시트의 머리글 아래에 입력하세요. 단어명은 필수입니다.","작업구분은 신규, 변경, 폐기 또는 공란입니다. 공란은 단어명으로 판별합니다.","변경 시 빈 칸은 기존 값을 사용합니다. 폐기는 단어명과 작업구분만 입력하세요.","신규 신청 전 영문명, 영문약어명과 설명을 채우세요. 분류어여부는 Y 또는 N입니다."))
                    guide.createRow(n++).createCell(0).setCellValue(note);
            }else{
            for(String note:List.of("첫 번째 시트의 머리글은 변경하지 마세요. 데이터는 2행부터 입력합니다.",
              "표준구분은 등록된 코드나 명칭으로 입력하세요. 업로드에서 구분을 선택한 경우 비워도 됩니다.",
              "분류어여부는 Y 또는 N, 구성단어는 승인된 단어명을 쉼표로 구분합니다.",
              "데이터타입은 VARCHAR, CHAR, NUMBER, NUMERIC, DATE, DATETIME입니다.",
              "도메인명은 해당 표준구분의 승인된 도메인 또는 코드와 일치해야 합니다.",
              "각 정상 행은 검토를 위한 신규 임시저장 건으로 추가됩니다."))
                guide.createRow(n++).createCell(0).setCellValue(note);
            guide.createRow(n++).createCell(0).setCellValue(switch(targetTypeCd){
                case "WORD"->"필수 예시 · 기관표준 | 고객 | Customer | CUST | N | 서비스를 이용하는 개인 또는 법인";
                case "DOMAIN"->"예시 · 기관표준 | 금액 | AMT | 금액 | NUMBER | 13 | 2 | 거래 금액의 표현 | 금액 (약어·구성단어·소수점 선택)";
                default->"필수 예시 · 기관표준 | 상태코드 | STS_CD | 상태코드 | 상태,코드 | 처리 상태 구분";
            });
            }
            var format=wb.createCellStyle();
            format.setDataFormat(wb.createDataFormat().getFormat("@"));
            for(int idx=0;idx<custom.size();idx++){
                var f=custom.get(idx);
                sheet.setDefaultColumnStyle(HEADERS.get(targetTypeCd).size()+idx,format);
                guide.createRow(n++).createCell(0).setCellValue(f.head()+" · "+(f.required()?"필수":"선택")+" · "+
                    (f.options().isEmpty()?f.maxLength()+"자 이내":(f.multi()?"복수 선택은 | 로 구분 · ":"하나 선택 · ")+String.join(", ",f.options()))+" "+f.hint());
            }
            guide.setColumnWidth(0,26000);wb.write(out);
            return ResponseEntity.ok().header("Content-Disposition","attachment; filename=\"template_"+targetTypeCd+".xlsx\"")
                .contentType(MediaType.parseMediaType("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet")).body(out.toByteArray());
        }
    }
    static String lookup(List<Word> rows,String name,String... types){
        return rows.stream().filter(w->List.of(types).contains(w.targetTypeCd())&&w.wordNm().equals(name.strip()))
            .map(Word::wordId).findFirst().orElseThrow(()->new Invalid(400,"IF1003","승인 항목 없음 · "+name));
    }
    private Form form(String kind,List<String> cells){
        String div=api.workflow().jdbc().queryForObject("SELECT coalesce((SELECT code FROM tbst_division WHERE label=?),?)",String.class,cells.get(0),cells.get(0));
        String english="",abbr=cells.get(2),flag="N",desc=cells.get(5);
        var d=new Attributes();
        if(kind.equals("WORD")){
            english=cells.get(2);abbr=cells.get(3);flag=cells.get(4);
        }else{
            var rows=db.catalog(div);
            String parts;
            if(kind.equals("DOMAIN")){
                d.groupNm=cells.get(3);d.dataType=cells.get(4);
                d.length=Integer.parseInt(cells.get(5));d.scale=cells.get(6).isEmpty()?0:Integer.parseInt(cells.get(6));
                desc=cells.get(7);parts=cells.get(8);
            }else{
                d.domainId=lookup(rows,cells.get(3),"DOMAIN","CODE");parts=cells.get(4);check(!parts.isBlank()&&!abbr.isBlank()&&!desc.isBlank(),"구성단어, 영문약어명, 설명을 확인하세요.");
            }
            if(!parts.isBlank())for(var part:parts.split(","))d.parts.add(lookup(rows,part,"WORD"));
        }
        return new Form(null,null,null,div,"NEW","TEMP",cells.get(1),english,abbr,flag,desc,kind,d);
    }
    @PostMapping("/upload")
    Object upload(Principal user,@RequestParam String targetTypeCd,@RequestParam String stdDivCd,@RequestParam MultipartFile file){
        api.workflow().require(user,"writer");
        if(file.getSize()>10485760)throw new Invalid(400,"IF1002","최대 10MB까지 가능합니다.");
        if(!trim(file.getOriginalFilename()).toLowerCase().matches(".*[.]xlsx?"))throw new Invalid(400,"IF1001","xls 또는 xlsx 파일을 선택하세요.");
        check(HEADERS.containsKey(targetTypeCd)&&!targetTypeCd.endsWith("_BATCH"),"단어·도메인·용어만 지원합니다.");
        var header=new ArrayList<>(HEADERS.get(targetTypeCd));
        var custom=api.fields().active(targetTypeCd);
        for(var f:custom)header.add(f.head());
        var errors=new ArrayList<Map<String,Object>>();
        var ids=new ArrayList<String>();
        try(var in=file.getInputStream();var wb=WorkbookFactory.create(in)){
            var sheet=wb.getSheetAt(0);var fmt=new DataFormatter(Locale.ROOT);
            if(sheet.getRow(0)==null||sheet.getRow(0).getLastCellNum()!=header.size())throw new Invalid(400,"IF1003","열 수가 양식과 다릅니다.");
            for(int i=0;i<header.size();i++)if(!header.get(i).equals(fmt.formatCellValue(sheet.getRow(0).getCell(i))))
                throw new Invalid(400,"IF1003","양식의 머리글과 일치하지 않습니다.");
            for(var row:sheet){
                if(row.getRowNum()==0)continue;
                var cells=new ArrayList<String>();
                for(int i=0;i<header.size();i++)cells.add(fmt.formatCellValue(row.getCell(i)).strip());
                if(cells.stream().allMatch(String::isBlank))continue;
                try{
                    if(cells.getFirst().isBlank())cells.set(0,stdDivCd);
                    var item=form(targetTypeCd,cells);
                    for(int i=0;i<custom.size();i++)
                        item.detail().custom.put(custom.get(i).id(),cells.get(HEADERS.get(targetTypeCd).size()+i));
                    api.fields().validate(targetTypeCd,item.detail(),true,null);
                    check(stdDivCd.isBlank()||stdDivCd.equals(item.stdDivCd()),"선택한 표준구분과 행이 일치하지 않습니다.");
                    var result=(Map<?,?>)api.save(user,item);
                    ids.add(((Word)result.get("data")).reqId());
                }catch(Invalid|IllegalArgumentException ex){
                    String message=ex instanceof Invalid invalid?invalid.p.message():"입력 형식이나 숫자 값을 확인하세요.";
                    String field=header.stream().filter(message::contains).findFirst().orElseGet(()->{for(int i=0;i<header.size();i++)if(cells.get(i).isBlank())return header.get(i);return "입력값";});
                    errors.add(Map.of("rowNo",row.getRowNum()+1,"fieldNm",field,"errorMsg",message));
                }
            }
        }catch(Invalid ex){throw ex;}
        catch(IOException|org.apache.poi.EncryptedDocumentException|IllegalArgumentException ex){
            throw new Invalid(400,"IF1001","암호화되지 않은 올바른 Excel 파일을 사용하세요.");
        }
        return ok(Map.of("createdReqIds",ids,"successCount",ids.size(),"failCount",errors.size(),"errors",errors));
    }
}
