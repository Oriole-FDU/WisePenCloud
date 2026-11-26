package com.oriole.wisepen.web.app.domain.dto.req;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import static com.oriole.wisepen.web.app.constant.WebAppValidationMsg.RESOURCE_ID_NOT_BLANK;
import static com.oriole.wisepen.web.app.constant.WebAppValidationMsg.STATE_KEY_NOT_BLANK;
import static com.oriole.wisepen.web.app.constant.WebAppValidationMsg.STATE_KEY_TOO_LONG;
import static com.oriole.wisepen.web.app.constant.WebAppValidationMsg.STATE_VALUE_NOT_BLANK;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class SingleHtmlPageStateSetRequest {
    @NotBlank(message = RESOURCE_ID_NOT_BLANK)
    private String resourceId;

    @NotBlank(message = STATE_KEY_NOT_BLANK)
    @Size(max = 128, message = STATE_KEY_TOO_LONG)
    private String key;

    @NotBlank(message = STATE_VALUE_NOT_BLANK)
    private String value;
}
