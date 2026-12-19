package com.sporthub.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.sporthub.exception.ConflictException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.test.util.ReflectionTestUtils;

import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class PayosGatewayTest {
    @Test
    void verifiesOfficialPublishedWebhookVectorAndRejectsTampering() throws Exception {
        var json = new ObjectMapper();
        var data =
                json.readTree(
                        """
            {"orderCode":123,"amount":3000,"description":"VQRIO123","accountNumber":"12345678","reference":"TF230204212323","transactionDateTime":"2023-02-04 18:25:00","currency":"VND","paymentLinkId":"124c33293c43417ab7879e14c8d9eb18","code":"00","desc":"Thành công","counterAccountBankId":"","counterAccountBankName":"","counterAccountName":"","counterAccountNumber":"","virtualAccountName":"","virtualAccountNumber":""}
            """);
        String key = "1a54716c8f0efb2744fb28b6e38b25da7f67a925d98bc1c18bd8faaecadd7675";
        String signature = "412e915d2871504ed31be63c8f62a149a4410d34c4c42affc9006ef9917eaa03";
        assertTrue(PayosGateway.valid(data, signature, key));
        ((com.fasterxml.jackson.databind.node.ObjectNode) data).put("amount", 3001);
        assertFalse(PayosGateway.valid(data, signature, key));
        assertFalse(PayosGateway.valid(data, "invalid", key));
    }

    @Test
    void disabledConfigurationNeverCallsProvider() {
        var gateway = new PayosGateway(new MockEnvironment(), new ObjectMapper());
        assertFalse(gateway.enabled());
        assertThrows(
                com.sporthub.exception.ConflictException.class,
                () -> gateway.create(1, 1000, 1, 1L));
    }

    @Test
    void lookupVerifiesTheSignatureIncludingTheTransferAndUsesOnlyTheSavedLink() throws Exception {
        var json = new ObjectMapper();
        var envelope =
                (ObjectNode)
                        json.readTree(
                                """
                {"code":"00","data":{"status":"PAID","id":"saved-link","transactions":[
                  {"reference":"TF123","transactionDateTime":"2030-01-01T10:00:00+07:00","amount":3000}
                ],"orderCode":123,"amountPaid":3000,"amount":3000,"amountRemaining":0}}
                """);
        String message =
                "amount=3000&amountPaid=3000&amountRemaining=0&id=saved-link&orderCode=123&status=PAID"
                        + "&transactions=[{\"amount\":3000,\"reference\":\"TF123\",\"transactionDateTime\":\"2030-01-01T10:00:00+07:00\"}]";
        envelope.put("signature", PayosGateway.sign(message, "test-key"));
        var gateway = testGateway(json);
        var http = mock(HttpClient.class);
        ReflectionTestUtils.setField(gateway, "http", http);
        HttpResponse<String> response = mock();
        when(http.send(any(HttpRequest.class), any(HttpResponse.BodyHandler.class)))
                .thenReturn(response);
        when(response.statusCode()).thenReturn(200);
        when(response.body()).thenAnswer(call -> envelope.toString());

        assertEquals("PAID", gateway.lookup("saved-link").path("status").asText());
        verify(http)
                .send(
                        argThat(
                                request ->
                                        request.method().equals("GET")
                                                && request.uri()
                                                        .toString()
                                                        .equals(
                                                                "https://api-merchant.payos.vn/v2/payment-requests/saved-link")
                                                && request.headers()
                                                        .firstValue("x-client-id")
                                                        .orElseThrow()
                                                        .equals("test-client")),
                        any());
        ((ObjectNode) envelope.path("data").path("transactions").get(0)).put("amount", 1);
        assertThrows(ConflictException.class, () -> gateway.lookup("saved-link"));
    }

    @Test
    void rejectedCreateNeverLooksUpAndAdoptsAnotherDatabasesOrder() throws Exception {
        var gateway = testGateway(new ObjectMapper());
        var http = mock(HttpClient.class);
        ReflectionTestUtils.setField(gateway, "http", http);
        HttpResponse<String> response = mock();
        when(http.send(any(HttpRequest.class), any(HttpResponse.BodyHandler.class)))
                .thenReturn(response);
        when(response.statusCode()).thenReturn(200);
        when(response.body()).thenReturn("{\"code\":\"01\",\"desc\":\"duplicate order\"}");

        assertThrows(
                ConflictException.class, () -> gateway.create(1_000_000_000_000_001L, 3000, 1, 1L));
        verify(http).send(argThat(request -> request.method().equals("POST")), any());
        verifyNoMoreInteractions(http);
    }

    @ParameterizedTest
    @ValueSource(strings = {"http://localhost:5173", "https://app.example.test"})
    void createsPaymentWithConfiguredReturnAndCancelUrls(String frontendOrigin) throws Exception {
        var json = spy(new ObjectMapper());
        var env =
                testEnvironment()
                        .withProperty("PAYOS_RETURN_URL", frontendOrigin + "/payment")
                        .withProperty("PAYOS_CANCEL_URL", frontendOrigin + "/payment?closed=1");
        var gateway = new PayosGateway(env, json);
        var http = mock(HttpClient.class);
        ReflectionTestUtils.setField(gateway, "http", http);
        HttpResponse<String> response = mock();
        var data = json.createObjectNode().put("paymentLinkId", "saved-link");
        String signature = PayosGateway.sign("paymentLinkId=saved-link", "test-key");
        var envelope = json.createObjectNode().put("code", "00").put("signature", signature);
        envelope.set("data", data);
        when(http.send(any(HttpRequest.class), any(HttpResponse.BodyHandler.class)))
                .thenReturn(response);
        when(response.statusCode()).thenReturn(200);
        when(response.body()).thenReturn(envelope.toString());

        assertEquals("saved-link", gateway.create(123, 3000, 1, 7L).path("paymentLinkId").asText());
        var body = ArgumentCaptor.forClass(Object.class);
        verify(json).writeValueAsString(body.capture());
        var submitted = json.valueToTree(body.getValue());
        assertEquals(frontendOrigin + "/payment?bookingId=7", submitted.path("returnUrl").asText());
        assertEquals(
                frontendOrigin + "/payment?closed=1&bookingId=7",
                submitted.path("cancelUrl").asText());
        verify(http)
                .send(
                        argThat(
                                request ->
                                        request.method().equals("POST")
                                                && request.uri()
                                                        .toString()
                                                        .equals(
                                                                "https://api-merchant.payos.vn/v2/payment-requests")),
                        any());
        verifyNoMoreInteractions(http);
    }

    private static MockEnvironment testEnvironment() {
        return new MockEnvironment()
                .withProperty("PAYOS_ENABLED", "true")
                .withProperty("PAYOS_CLIENT_ID", "test-client")
                .withProperty("PAYOS_API_KEY", "test-api")
                .withProperty("PAYOS_CHECKSUM_KEY", "test-key");
    }

    private static PayosGateway testGateway(ObjectMapper json) {
        return new PayosGateway(
                testEnvironment()
                        .withProperty("PAYOS_RETURN_URL", "http://localhost:5173/payment")
                        .withProperty("PAYOS_CANCEL_URL", "http://localhost:5173/payment"),
                json);
    }
}
