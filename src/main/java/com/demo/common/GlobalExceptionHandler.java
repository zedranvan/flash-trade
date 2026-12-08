package com.demo.common;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.web.servlet.resource.NoResourceFoundException;

@RestControllerAdvice
public class GlobalExceptionHandler
{
    // 拦截我们自己抛出的业务异常（400 / 404 / 409 等）
    @ExceptionHandler(BizException.class)
    public ResponseEntity<ApiResponse<Void>>handleBiz(BizException e)
    {
        return ResponseEntity
               .status(e.getCode())
               .body(ApiResponse.error(e.getCode(), e.getMessage()));
    }

    @ExceptionHandler(NoResourceFoundException.class)
    public ResponseEntity<ApiResponse<Void>> handleNotFound(NoResourceFoundException e)
    {
        return ResponseEntity
               .status(404)
               .body(ApiResponse.error(404, "資源不存在"));
    }

    // 兜底拦截未预料的系统崩溃，不把底层报错裸奔给外部
    @ExceptionHandler(Exception.class)
    public ResponseEntity<ApiResponse<Void>>handleUnkonw(Exception e)
    {
        e.printStackTrace();

        return ResponseEntity
               .status(500)
               .body(ApiResponse.error(
               	500,
               	"服務器內部錯誤"
               ));
    }

    @ExceptionHandler(DuplicateKeyException.class)
    public ResponseEntity<ApiResponse<Void>>handleDuplicate(DuplicateKeyException e)
    {
    	return ResponseEntity
    			.status(409)
    			.body(ApiResponse.error(
    				409,
    				"請勿重複下單"
    			));
    }

}