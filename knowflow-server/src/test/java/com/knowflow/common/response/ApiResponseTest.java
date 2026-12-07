package com.knowflow.common.response;

import com.knowflow.common.exception.ErrorCode;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class ApiResponseTest {

    @Test
    void successUsesCode200AndEchoesData() {
        ApiResponse<Map<String, String>> response = ApiResponse.success(Map.of("status", "UP"));

        assertThat(response.code()).isEqualTo(200);
        assertThat(response.message()).isEqualTo("success");
        assertThat(response.data()).containsEntry("status", "UP");
    }

    @Test
    void failureKeepsStableErrorCode() {
        ApiResponse<Void> response = ApiResponse.failure(ErrorCode.VALIDATION_FAILED);

        assertThat(response.code()).isEqualTo(400);
        assertThat(response.message()).isEqualTo("请求参数校验失败");
        assertThat(response.data()).isNull();
    }
}
