package com.ashadkhan.wallet.refund;

import java.math.BigDecimal;
import java.net.URI;
import java.util.List;
import java.util.regex.Pattern;

import com.ashadkhan.wallet.common.ApiException;
import com.ashadkhan.wallet.common.ApiHeaders;
import com.ashadkhan.wallet.common.ErrorCode;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * The human side of refunds: the approval queue, approve, reject, and requests made by an operator.
 * Internal network only, like every /api/v1/admin path. {@code X-Operator-Id} identifies the
 * operator; it is recorded with each decision, and the requester of a refund cannot approve it.
 */
@RestController
@RequestMapping("/api/v1/admin/refunds")
public class RefundAdminController {

    private static final Pattern OPERATOR_ID = Pattern.compile("[A-Za-z0-9._@-]{1,80}");

    private final RefundService refunds;

    public RefundAdminController(RefundService refunds) {
        this.refunds = refunds;
    }

    /** {@code ?status=PENDING_APPROVAL} is the approvers' inbox, oldest first. */
    @GetMapping
    public List<RefundView> list(@RequestParam(required = false) RefundStatus status,
                                 @RequestParam(defaultValue = "50") int limit) {
        return refunds.list(status, limit);
    }

    @GetMapping("/{refundId}")
    public RefundView get(@PathVariable long refundId) {
        return refunds.get(refundId);
    }

    @PostMapping
    public ResponseEntity<RefundView> request(@RequestHeader(ApiHeaders.OPERATOR_ID) String operatorId,
                                              @Valid @RequestBody CreateRefundRequest request) {
        RefundView refund = refunds.request(request.paymentId(), request.amount(), request.reason(), actor(operatorId));
        return ResponseEntity.created(URI.create("/api/v1/admin/refunds/" + refund.refundId())).body(refund);
    }

    @PostMapping("/{refundId}/approve")
    public RefundView approve(@RequestHeader(ApiHeaders.OPERATOR_ID) String operatorId, @PathVariable long refundId,
                              @Valid @RequestBody(required = false) RefundDecision decision) {
        return refunds.approve(refundId, actor(operatorId), decision == null ? null : decision.note());
    }

    @PostMapping("/{refundId}/reject")
    public RefundView reject(@RequestHeader(ApiHeaders.OPERATOR_ID) String operatorId, @PathVariable long refundId,
                             @Valid @RequestBody RefundDecision decision) {
        return refunds.reject(refundId, actor(operatorId), decision.note());
    }

    /** "priya" becomes "operator:priya", the actor recorded in the refund and the audit log. */
    static String actor(String operatorId) {
        if (operatorId == null || !OPERATOR_ID.matcher(operatorId).matches()) {
            throw new ApiException(ErrorCode.VALIDATION_FAILED,
                    ApiHeaders.OPERATOR_ID + " must be 1-80 letters, digits or . _ @ -");
        }
        return "operator:" + operatorId;
    }

    public record CreateRefundRequest(@NotNull @Positive Long paymentId,
                                      @NotNull @Positive BigDecimal amount,
                                      @NotBlank @Size(max = 500) String reason) {
    }

    public record RefundDecision(@Size(max = 500) String note) {
    }
}
