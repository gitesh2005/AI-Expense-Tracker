package com.gitu.expense_tracker.controller;

import com.gitu.expense_tracker.exception.RequestBodyTooLargeException;
import org.springframework.core.MethodParameter;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpInputMessage;
import org.springframework.http.converter.HttpMessageConverter;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.servlet.mvc.method.annotation.RequestBodyAdviceAdapter;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.lang.reflect.Type;

@RestControllerAdvice
class JsonBodyLimit extends RequestBodyAdviceAdapter {
    private static final int MAX_JSON_BYTES = 16 * 1024;

    @Override
    public boolean supports(MethodParameter parameter, Type targetType,
                            Class<? extends HttpMessageConverter<?>> converterType) {
        return parameter.hasParameterAnnotation(RequestBody.class);
    }

    @Override
    public HttpInputMessage beforeBodyRead(HttpInputMessage input, MethodParameter parameter,
                                           Type targetType, Class<? extends HttpMessageConverter<?>> converterType)
            throws IOException {
        if (input.getHeaders().getContentLength() > MAX_JSON_BYTES) {
            throw new RequestBodyTooLargeException();
        }
        byte[] body = input.getBody().readNBytes(MAX_JSON_BYTES + 1);
        if (body.length > MAX_JSON_BYTES) {
            throw new RequestBodyTooLargeException();
        }

        return new HttpInputMessage() {
            @Override
            public HttpHeaders getHeaders() {
                return input.getHeaders();
            }

            @Override
            public InputStream getBody() {
                return new ByteArrayInputStream(body);
            }
        };
    }
}
