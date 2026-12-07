package com.knowflow.common.response;

import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class PageResponseTest {

    @Test
    void mapsMyBatisPageToContract() {
        Page<String> page = new Page<>(2, 10);
        page.setRecords(List.of("a", "b"));
        page.setTotal(12);

        PageResponse<String> response = PageResponse.of(page);

        assertThat(response.records()).containsExactly("a", "b");
        assertThat(response.total()).isEqualTo(12);
        assertThat(response.page()).isEqualTo(2);
        assertThat(response.size()).isEqualTo(10);
    }

    @Test
    void nullRecordsBecomeEmptyList() {
        PageResponse<String> response = PageResponse.of(null, 0, 1, 10);
        assertThat(response.records()).isEmpty();
    }
}
