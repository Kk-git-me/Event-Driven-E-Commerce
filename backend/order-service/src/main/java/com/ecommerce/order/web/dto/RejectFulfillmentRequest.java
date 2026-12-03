package com.ecommerce.order.web.dto;

import jakarta.validation.constraints.Size;

public record RejectFulfillmentRequest(
        @Size(max = 500) String reason
) {}
