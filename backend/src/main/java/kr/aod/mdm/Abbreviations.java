package kr.aod.mdm;

import java.util.*;
import static kr.aod.mdm.WordRules.*;

final class Abbreviations {
    private final Policy policy;
    private final java.util.function.Predicate<String> used;
    private final int reserved;
    private final Map<String,Convention> conventions;
    private int budget=50000;
    private Abbreviations(Policy policy,java.util.function.Predicate<String> used,int reserved){
        this.policy=policy;
        this.used=used;this.reserved=reserved;
        this.conventions=policy.conventions();
    }
    static String generate(String eng,Policy policy,java.util.function.Predicate<String> used,int reserved){
        var generator=new Abbreviations(policy,used,reserved);
        var tokens=Arrays.stream(eng.split(" ")).filter(t->!Set.of("A","AN","THE").contains(t)).toList();
        var main=tokens.stream().filter(t->!Set.of("AND","OR","THAT").contains(t)).toList();
        var full=generator.conventions.get(eng);
        if(full!=null && generator.available(full.value()))return full.value();
        String result=generator.tryTokens(main);
        if(result==null && policy.conjunctions() && !main.equals(tokens))result=generator.tryTokens(tokens);
        WordApi.check(result!=null,"사용 가능한 약어가 없습니다. 영문명 또는 약어 길이와 관용 약어를 확인하세요.");
        return result;
    }
    private boolean available(String s){
        return s.length()>=policy.min() && s.length()<=policy.max() && !used.test(s);
    }
    private String tryTokens(List<String> input){
        if(input.isEmpty())return null;
        var tokens=input.stream().limit(5).toList();
        int n=tokens.size();
        String plain=String.join("",tokens);
        if(policy.shortNames() && plain.length()<=4 && available(plain))return plain;
        var fixed=tokens.stream().map(conventions::get).toList();
        if(n<5 && policy.pairs().equals("AUTO") && fixed.stream().allMatch(Objects::nonNull)){
            String joined=String.join("",fixed.stream().map(Convention::value).toList());
            if(joined.length()<=policy.preferred() && available(joined))return joined;
        }
        int preferred=policy.preferred();
        if(n==2 && !policy.pairs().equals("AUTO"))preferred=policy.pairs().equals("2+2")?4:5;
        if(n==5)preferred=5;
        var lengths=new ArrayList<Integer>();
        for(int i=policy.min();i<=Math.min(policy.max(),plain.length());i++)lengths.add(i);
        final int target=preferred;
        lengths.sort(Comparator.comparingInt(i->Math.abs(i-target)));
        for(int length:lengths){
            int[] sizes=new int[n];
            for(int i=0;i<Math.min(n,length);i++)sizes[i]=1;
            // Extra positions go to the last words first (1+2+2, 1+1+1+2).
            boolean left=n==2 && (policy.pairs().equals("3+2") ||
                policy.pairs().equals("AUTO") && fixed.getFirst()!=null && fixed.getFirst().value().length()==3);
            for(int i=n;i<length;){
                for(int j=0;j<n && i<length;j++){
                    int k=left?j:n-1-j;
                    if(sizes[k]<tokens.get(k).length()){sizes[k]++;i++;}
                }
            }
            for(boolean vowels:new boolean[]{false,true}){
                var options=new ArrayList<List<String>>();
                for(int i=0;i<n;i++)options.add(variants(tokens.get(i),sizes[i],vowels));
                if(options.stream().anyMatch(List::isEmpty))continue;
                String result=combine(options,0,"");
                if(result!=null)return result;
            }
        }
        return null;
    }
    private String combine(List<List<String>> options,int index,String prefix){
        if(--budget<0)return null;
        if(index==options.size())return available(prefix)?prefix:null;
        for(String part:options.get(index)){
            String result=combine(options,index+1,prefix+part);
            if(result!=null || budget<=0)return result;
        }
        return null;
    }
    private static boolean vowel(char c){return "AEIOU".indexOf(c)>=0;}
    private List<String> variants(String word,int count,boolean vowels){
        if(count==0)return List.of("");
        var result=new LinkedHashSet<String>();
        var fixed=conventions.get(word);
        if(fixed!=null && fixed.value().length()==count)result.add(fixed.value());
        var order=new ArrayList<Integer>();
        var adjacent=new ArrayList<Integer>();
        var fallback=new ArrayList<Integer>();
        for(int i=1;i<word.length();i++){
            if(vowel(word.charAt(i)))fallback.add(i);
            else if(!Character.isDigit(word.charAt(i)) && i+1<word.length() && !vowel(word.charAt(i+1)))adjacent.add(i);
            else order.add(i);
        }
        order.addAll(adjacent);
        if(vowels)order.addAll(fallback);
        var chosen=new BitSet();
        chosen.set(0);
        choose(word,order,0,count-1,chosen,result);
        if(count==1 && reserved>0){
            for(int i:order)result.add(word.substring(i,i+1));
        }
        return new ArrayList<>(result);
    }
    private void choose(String word,List<Integer> order,int start,int remaining,BitSet chosen,Set<String> result){
        if(--budget<0 || result.size()>=Math.min(reserved+1,1024))return;
        if(remaining==0){
            StringBuilder s=new StringBuilder();
            for(int i=chosen.nextSetBit(0);i>=0;i=chosen.nextSetBit(i+1))s.append(word.charAt(i));
            result.add(s.toString());
            return;
        }
        for(int j=start;j<=order.size()-remaining && budget>0;j++){
            int i=order.get(j);
            chosen.set(i);
            choose(word,order,j+1,remaining-1,chosen,result);
            chosen.clear(i);
        }
    }
}
