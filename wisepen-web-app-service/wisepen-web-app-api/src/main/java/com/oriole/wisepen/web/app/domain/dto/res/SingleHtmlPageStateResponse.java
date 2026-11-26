package com.oriole.wisepen.web.app.domain.dto.res;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.Map;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class SingleHtmlPageStateResponse {
    private String resourceId;
    private Map<String, String> states;
}
