package kr.aod.mdm;

import java.util.*;
import java.util.function.Predicate;
import java.util.regex.Pattern;
import java.util.regex.PatternSyntaxException;
import static kr.aod.mdm.WordApi.*;

/** Compiled once per collection, before any source is opened. */
final class GenerationFilter {
    record Rule(String join,String field,String mode,String value){}
    // null inherits the parent list. An explicit empty list disables that filter.
    record Settings(List<Rule> include,List<Rule> exclude){
        Settings withOverrides(Settings local){
            if(local==null)return this;
            return new Settings(local.include==null?include:local.include,
                                local.exclude==null?exclude:local.exclude);
        }
        boolean inheritsBoth(){return include==null&&exclude==null;}
    }
    static final Settings EMPTY=new Settings(List.of(),List.of());
    private static final Map<String,Integer> FIELDS=Map.of(
        "table_en",4,"table_ko",5,"col_en",6,"col_ko",7,"data_type",8,"data_len",9);
    private final Predicate<String[]> include,exclude;
    int scanned,excluded;

    GenerationFilter(Settings settings){
        include=compile(settings.include,"수집대상",true);
        exclude=compile(settings.exclude,"제외대상",false);
    }

    boolean accepts(String[] row){
        scanned++;
        if(!include.test(row))return false;
        if(!exclude.test(row))return true;
        excluded++;
        return false;
    }

    private static Predicate<String[]> compile(List<Rule> rules,String label,boolean empty){
        check(rules!=null&&rules.size()<=50,label+" 조건은 최대 50개까지 등록할 수 있습니다.");
        if(rules.isEmpty())return row->empty;
        // Each OR starts a group. AND conditions within the group must all match.
        var groups=new ArrayList<List<Predicate<String[]>>>();
        for(int i=0;i<rules.size();i++){
            Rule rule=rules.get(i);
            String at=label+" "+(i+1)+"번째 조건 · ";
            check(rule!=null&&FIELDS.containsKey(trim(rule.field)),at+"항목을 선택하세요.");
            check("AND".equals(rule.join)||"OR".equals(rule.join),at+"AND 또는 OR를 선택하세요.");
            int field=FIELDS.get(rule.field.strip());
            String value=trim(rule.value);
            check(!value.isEmpty()&&value.length()<=512&&value.indexOf(0)<0,at+"값을 1~512자로 입력하세요.");
            Predicate<String> match=switch(trim(rule.mode)){
                case "PATTERN"->patterns(value,at);
                case "REGEX"->regex(value,at);
                default->throw new Invalid(400,"FILTER",at+"비교 방식을 선택하세요.");
            };
            if(i==0||"OR".equals(rule.join))groups.add(new ArrayList<>());
            groups.getLast().add(row->match.test(row[field]));
        }
        return row->{
            next: for(var group:groups){
                for(var condition:group)if(!condition.test(row))continue next;
                return true;
            }
            return false;
        };
    }

    private static Predicate<String> patterns(String input,String at){
        var options=new ArrayList<Predicate<String>>();
        for(String part:input.split(",",-1)){
            String pattern=part.strip().toUpperCase(Locale.ROOT);
            check(!pattern.isEmpty(),at+"쉼표 사이의 빈 값을 확인하세요.");
            // Only % is special. Underscores and all regex punctuation are literals.
            if(!pattern.contains("%"))options.add(pattern::equals);
            else{
                String[] pieces=pattern.split("%+",-1);
                String first=pieces[0],last=pieces[pieces.length-1];
                options.add(value->{
                    if(!value.startsWith(first)||!value.endsWith(last))return false;
                    int pos=first.length();
                    for(int i=1;i<pieces.length-1;i++){
                        int index=value.indexOf(pieces[i],pos);
                        if(index<0)return false;
                        pos=index+pieces[i].length();
                    }
                    return pos<=value.length()-last.length();
                });
            }
        }
        return text->{
            String upper=text.toUpperCase(Locale.ROOT);
            for(var option:options)if(option.test(upper))return true;
            return false;
        };
    }

    private static Predicate<String> regex(String expression,String at){
        try{
            Pattern re=Pattern.compile(expression,Pattern.CASE_INSENSITIVE|Pattern.UNICODE_CASE);
            return text->{
                try{return re.matcher(new BoundedText(text,at)).find();}
                catch(StackOverflowError e){throw invalidRegex(at);}
            };
        }catch(PatternSyntaxException e){
            throw new Invalid(400,"FILTER",at+"정규식을 확인하세요. "+e.getDescription());
        }catch(StackOverflowError e){throw invalidRegex(at);}
    }

    private static Invalid invalidRegex(String at){
        return new Invalid(400,"FILTER",at+"정규식이 너무 복잡합니다. 반복이나 중첩 조건을 줄이세요.");
    }

    // Limit regex backtracking work per cell, including repeated failed searches.
    private static final class BoundedText implements CharSequence {
        final String text,at;
        int remaining=250_000;
        BoundedText(String text,String at){this.text=text;this.at=at;}
        public int length(){return text.length();}
        public char charAt(int i){
            if(--remaining<0)throw invalidRegex(at);
            return text.charAt(i);
        }
        public CharSequence subSequence(int start,int end){return text.subSequence(start,end);}
        public String toString(){return text;}
    }
}
