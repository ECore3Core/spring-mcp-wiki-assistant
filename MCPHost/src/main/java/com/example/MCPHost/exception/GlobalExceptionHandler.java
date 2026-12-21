package com.example.MCPHost.exception;

import lombok.extern.slf4j.Slf4j;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.WebRequest;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;

import java.util.UUID;

@RestControllerAdvice
@Order(Ordered.HIGHEST_PRECEDENCE)
@Slf4j
public class GlobalExceptionHandler extends ResponseEntityExceptionHandler {

    @ExceptionHandler(AgentLimitExceededException.class)
    public ResponseEntity<Object> handleAgentLimit(AgentLimitExceededException ex, WebRequest request) {
        HttpStatus status = ex.getLimitType() == AgentLimitType.DURATION
                ? HttpStatus.GATEWAY_TIMEOUT : HttpStatus.BAD_GATEWAY;
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(status, ex.getMessage());
        problem.setProperty("code", "AGENT_" + ex.getLimitType().name() + "_LIMIT");
        return handleExceptionInternal(ex, problem, new HttpHeaders(), status, request);
    }

    @ExceptionHandler(InvalidModelResponseException.class)
    public ResponseEntity<Object> handleInvalidModelResponse(InvalidModelResponseException ex, WebRequest request) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(HttpStatus.BAD_GATEWAY, ex.getMessage());
        problem.setProperty("code", "INVALID_MODEL_RESPONSE");
        return handleExceptionInternal(ex, problem, new HttpHeaders(), HttpStatus.BAD_GATEWAY, request);
    }

    @ExceptionHandler(InvalidQuestionException.class)
    public ResponseEntity<Object> handleInvalidQuestion(InvalidQuestionException ex, WebRequest request) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST, ex.getMessage());
        problem.setProperty("code", "INVALID_QUESTION");
        return handleExceptionInternal(ex, problem, new HttpHeaders(), HttpStatus.BAD_REQUEST, request);
    }

    @ExceptionHandler(McpUnavailableException.class)
    public ResponseEntity<Object> handleMcpUnavailable(McpUnavailableException ex, WebRequest request) {
        String detail = ex.isWriteOutcomeUnknown()
                ? "Связь с MCP-сервером потеряна. Результат записи неизвестен: проверьте список статей перед повторным созданием."
                : "MCP-сервер недоступен или соединение прервано. Не удалось выполнить чтение после разрешённых попыток.";
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(HttpStatus.SERVICE_UNAVAILABLE, detail);
        problem.setProperty("code", ex.isWriteOutcomeUnknown() ? "MCP_WRITE_OUTCOME_UNKNOWN" : "MCP_UNAVAILABLE");
        return handleExceptionInternal(ex, problem, new HttpHeaders(), HttpStatus.SERVICE_UNAVAILABLE, request);
    }

    @ExceptionHandler(McpUpstreamException.class)
    public ResponseEntity<Object> handleMcpUpstream(McpUpstreamException ex, WebRequest request) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(HttpStatus.BAD_GATEWAY,
                "MCP-сервер вернул ошибку протокола. Операция автоматически не повторялась.");
        problem.setProperty("code", "MCP_PROTOCOL_ERROR");
        return handleExceptionInternal(ex, problem, new HttpHeaders(), HttpStatus.BAD_GATEWAY, request);
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<Object> handleUnexpected(Exception ex, WebRequest request) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(HttpStatus.INTERNAL_SERVER_ERROR,
                "Внутренняя ошибка хоста. Для диагностики используйте errorId из ответа.");
        problem.setProperty("code", "INTERNAL_ERROR");
        return handleExceptionInternal(ex, problem, new HttpHeaders(), HttpStatus.INTERNAL_SERVER_ERROR, request);
    }

    @Override
    protected ResponseEntity<Object> handleExceptionInternal(Exception ex, Object body, HttpHeaders headers,
            HttpStatusCode status, WebRequest request) {
        ResponseEntity<Object> response = super.handleExceptionInternal(ex, body, headers, status, request);
        if (response == null) return null;
        String errorId = UUID.randomUUID().toString();
        if (response.getBody() instanceof ProblemDetail problem) {
            problem.setProperty("errorId", errorId);
        }
        log.warn("HTTP error: errorId={}, status={}, exception={}, cause={}", errorId, status.value(),
                ex.getClass().getSimpleName(),
                ex.getCause() == null ? "none" : ex.getCause().getClass().getSimpleName());
        return response;
    }
}
