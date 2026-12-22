package kr.aod.mdm;

import java.time.Instant;

record Word(String reqId, String wordId, String stdDivCd, String applyType, String statusCd,
            String wordNm, String engNm, String engAbbrNm, String classYn, String wordDesc,
            String applicant, Instant applyDtm, Instant processedDtm, String processor,
            String rejectReason, String baseId, String targetTypeCd,
            @com.fasterxml.jackson.annotation.JsonIgnore String attrs) {
    @com.fasterxml.jackson.annotation.JsonProperty("detail")
    public Attributes detail(){ return Attributes.parse(attrs); }
}
