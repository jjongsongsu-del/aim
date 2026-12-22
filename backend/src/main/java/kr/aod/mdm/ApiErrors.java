package kr.aod.mdm;

import java.util.*;
import org.springframework.web.bind.annotation.*;
import org.springframework.http.ResponseEntity;
import org.springframework.web.multipart.MaxUploadSizeExceededException;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.dao.DuplicateKeyException;

@RestControllerAdvice
class ApiErrors {
    @ExceptionHandler(WordApi.Invalid.class)
    ResponseEntity<?> validation(WordApi.Invalid error){
        var p=error.p;
        return ResponseEntity.status(p.code()).body(Map.of("success",false,"errorCode",p.key(),"message",p.message()));
    }
    @ExceptionHandler(org.springframework.dao.DataAccessException.class)
    ResponseEntity<?> storage(org.springframework.dao.DataAccessException error){
        org.slf4j.LoggerFactory.getLogger(ApiErrors.class).error("Database request failed ({})",error.getClass().getSimpleName());
        return validation(new WordApi.Invalid(500,"SYS9999","데이터 처리 중 오류가 발생했습니다."));
    }
    @ExceptionHandler({org.springframework.web.bind.MissingServletRequestParameterException.class,
        org.springframework.web.method.annotation.MethodArgumentTypeMismatchException.class,
        org.springframework.web.multipart.support.MissingServletRequestPartException.class,HttpMessageNotReadableException.class,IllegalArgumentException.class,DuplicateKeyException.class,MaxUploadSizeExceededException.class})
    ResponseEntity<?> malformed(Exception e){
        if(e instanceof MaxUploadSizeExceededException)return validation(new WordApi.Invalid(400,"IF1002","파일 크기는 최대 10MB입니다."));
        if(e instanceof DuplicateKeyException)return validation(new WordApi.Invalid(409,"CMN0003","이미 등록된 항목입니다."));
        return validation(new WordApi.Invalid(400,"VAL0001","입력한 값과 데이터 형식을 확인하세요."));
    }
}
