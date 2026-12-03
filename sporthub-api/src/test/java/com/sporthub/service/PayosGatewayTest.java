package com.sporthub.service;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;
import static org.junit.jupiter.api.Assertions.*;

class PayosGatewayTest {
    @Test void verifiesOfficialPublishedWebhookVectorAndRejectsTampering() throws Exception {
        var json=new ObjectMapper();
        var data=json.readTree("""
            {"orderCode":123,"amount":3000,"description":"VQRIO123","accountNumber":"12345678","reference":"TF230204212323","transactionDateTime":"2023-02-04 18:25:00","currency":"VND","paymentLinkId":"124c33293c43417ab7879e14c8d9eb18","code":"00","desc":"Thành công","counterAccountBankId":"","counterAccountBankName":"","counterAccountName":"","counterAccountNumber":"","virtualAccountName":"","virtualAccountNumber":""}
            """);
        String key="1a54716c8f0efb2744fb28b6e38b25da7f67a925d98bc1c18bd8faaecadd7675";
        String signature="412e915d2871504ed31be63c8f62a149a4410d34c4c42affc9006ef9917eaa03";
        assertTrue(PayosGateway.valid(data,signature,key));
        ((com.fasterxml.jackson.databind.node.ObjectNode)data).put("amount",3001);
        assertFalse(PayosGateway.valid(data,signature,key));
        assertFalse(PayosGateway.valid(data,"invalid",key));
    }
    @Test void disabledConfigurationNeverCallsProvider() {
        var gateway=new PayosGateway(new MockEnvironment(),new ObjectMapper());
        assertFalse(gateway.enabled()); assertThrows(com.sporthub.exception.ConflictException.class,()->gateway.create(1,1000,1,1L));
    }
}
