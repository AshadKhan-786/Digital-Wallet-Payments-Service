package com.ashadkhan.wallet.ledger;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Operations endpoint. In the AWS deployment /api/v1/admin/** is not routed by API Gateway; it is
 * reachable only from inside the VPC.
 */
@RestController
@RequestMapping("/api/v1/admin/ledger")
public class LedgerAdminController {

    private final LedgerIntegrityService integrity;

    public LedgerAdminController(LedgerIntegrityService integrity) {
        this.integrity = integrity;
    }

    @GetMapping("/integrity")
    public IntegrityReport integrity() {
        return integrity.check();
    }
}
