package com.tosan.tools.otpgenerator.service;

import com.tosan.tools.otpgenerator.exception.OtpException;
import com.tosan.tools.otpgenerator.TestFixtures;
import com.tosan.tools.otpgenerator.TestFixtures.TestOtpRequest;
import com.tosan.tools.otpgenerator.TestFixtures.TestOtpVerificationRequest;
import com.tosan.tools.otpgenerator.TestFixtures.TestOtpData;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.when;

/**
 * @author T.Sadeh
 * @since 28-06-2026
 */
class OcraOtpProvider_validateUTest extends AbstractOcraOtpProviderUTest {

    @Test
    void validOtp_succeedsAndMarksOtpAsConsumed() {

        TestOtpData transactionData = sampleTransactionData();
        TestOtpRequest generateRequest = TestFixtures.otpRequest(USER_ID, transactionData);

        when(secretKeyProvider.getSecretKey(USER_ID)).thenReturn(TestFixtures.validSecretKey());
        when(userTransactionManager.getRegisteredTransaction(eq(USER_ID), any()))
                .thenReturn(cachedOtpData(generateRequest, 1L));

        String generatedOtp = ocraOtpProvider.generate(generateRequest);

        TestOtpVerificationRequest verificationRequest =
                TestFixtures.otpVerificationRequest(USER_ID, transactionData, generatedOtp);

        assertDoesNotThrow(() -> ocraOtpProvider.validate(verificationRequest));

        InOrder inOrder = inOrder(consumptionMarker);
        inOrder.verify(consumptionMarker).checkOtpConsumption(eq(USER_ID), any(), anyLong());
        inOrder.verify(consumptionMarker).markOtpConsumed(eq(USER_ID), any(), anyLong());
    }

    @Test
    void otpExpirationFromVerificationRequest_isConvertedToTimeCounter() throws Exception {

        TestOtpData transactionData = sampleTransactionData();
        TestOtpRequest generateRequest = TestFixtures.otpRequest(USER_ID, transactionData);
        generateRequest.setOtpExpiration(60L);

        when(secretKeyProvider.getSecretKey(USER_ID)).thenReturn(TestFixtures.validSecretKey());
        when(userTransactionManager.getRegisteredTransaction(eq(USER_ID), any()))
                .thenReturn(cachedOtpData(generateRequest, 1L));

        String generatedOtp = invokeGenerateOtp(TestFixtures.validSecretKey(), cachedOtpData(generateRequest, 1L),
                timeStepUtil.currentTimeStep(60L));
        TestOtpVerificationRequest verificationRequest =
                TestFixtures.otpVerificationRequest(USER_ID, transactionData, generatedOtp, 6, 60L);

        assertDoesNotThrow(() -> ocraOtpProvider.validate(verificationRequest));
    }

    @Test
    void regenerateAfterConsumptionInSameTimeWindow_producesNewOtpThatValidates() {

        TestOtpData transactionData = sampleTransactionData();
        TestOtpRequest generateRequest = TestFixtures.otpRequest(USER_ID, transactionData);

        when(secretKeyProvider.getSecretKey(USER_ID)).thenReturn(TestFixtures.validSecretKey());
        when(userTransactionManager.addTransaction(eq(USER_ID), any(), org.mockito.ArgumentMatchers.nullable(Long.class)))
                .thenReturn(1L)
                .thenReturn(2L);

        String firstOtp = ocraOtpProvider.generate(generateRequest);
        String secondOtp = ocraOtpProvider.generate(generateRequest);

        assertNotEquals(firstOtp, secondOtp);

        when(userTransactionManager.getRegisteredTransaction(eq(USER_ID), any()))
                .thenReturn(cachedOtpData(generateRequest, 2L));

        TestOtpVerificationRequest verificationRequest =
                TestFixtures.otpVerificationRequest(USER_ID, transactionData, secondOtp);

        assertDoesNotThrow(() -> ocraOtpProvider.validate(verificationRequest));

        InOrder inOrder = inOrder(consumptionMarker);
        inOrder.verify(consumptionMarker).checkOtpConsumption(eq(USER_ID), any(), eq(2L));
        inOrder.verify(consumptionMarker).markOtpConsumed(eq(USER_ID), any(), eq(2L));
    }

    @Test
    void previouslyConsumedOtp_doesNotValidateAgainstReissuedTransaction() {

        TestOtpData transactionData = sampleTransactionData();
        TestOtpRequest generateRequest = TestFixtures.otpRequest(USER_ID, transactionData);

        when(secretKeyProvider.getSecretKey(USER_ID)).thenReturn(TestFixtures.validSecretKey());
        when(userTransactionManager.addTransaction(eq(USER_ID), any(), org.mockito.ArgumentMatchers.nullable(Long.class))).thenReturn(1L);

        String firstOtp = ocraOtpProvider.generate(generateRequest);

        when(userTransactionManager.getRegisteredTransaction(eq(USER_ID), any()))
                .thenReturn(cachedOtpData(generateRequest, 2L));

        TestOtpVerificationRequest verificationRequest =
                TestFixtures.otpVerificationRequest(USER_ID, transactionData, firstOtp);

        OtpException exception = assertThrows(OtpException.class,
                () -> ocraOtpProvider.validate(verificationRequest));

        assertEquals("Invalid OTP", exception.getMessage());
    }

    @Test
    void transactionNotFoundInCache_throwsOtpExceptionWithTransactionExpiredMessage() {

        TestOtpData transactionData = sampleTransactionData();
        TestOtpRequest generateRequest = TestFixtures.otpRequest(USER_ID, transactionData);

        when(secretKeyProvider.getSecretKey(USER_ID)).thenReturn(TestFixtures.validSecretKey());
        when(userTransactionManager.getRegisteredTransaction(eq(USER_ID), any())).thenReturn(null);
        String generatedOtp = ocraOtpProvider.generate(generateRequest);

        TestOtpVerificationRequest request =
                TestFixtures.otpVerificationRequest(USER_ID, transactionData, generatedOtp);
        when(userTransactionManager.getRegisteredTransaction(eq(USER_ID), any())).thenReturn(null);

        OtpException exception = assertThrows(OtpException.class, () -> ocraOtpProvider.validate(request));

        assertEquals("Transaction expired or not found", exception.getMessage());
    }

    @Test
    void otpAlreadyConsumed_throwsOtpExceptionWithAlreadyUsedMessage() {

        TestOtpData transactionData = sampleTransactionData();
        TestOtpVerificationRequest request =
                TestFixtures.otpVerificationRequest(USER_ID, transactionData, "123456");

        when(userTransactionManager.getRegisteredTransaction(eq(USER_ID), any())).thenReturn(cachedOtpData(
                TestFixtures.otpRequest(USER_ID, transactionData), 1L));
        doThrow(new OtpException("OTP already used or expired"))
                .when(consumptionMarker).checkOtpConsumption(eq(USER_ID), any(), anyLong());

        OtpException exception = assertThrows(OtpException.class, () -> ocraOtpProvider.validate(request));

        assertEquals("OTP already used or expired", exception.getMessage());
    }

    @Test
    void incorrectOtpAcrossAllTimeWindows_throwsOtpExceptionWithInvalidOtpMessage() {

        TestOtpData transactionData = sampleTransactionData();
        TestOtpVerificationRequest request =
                TestFixtures.otpVerificationRequest(USER_ID, transactionData, "000000");

        when(userTransactionManager.getRegisteredTransaction(eq(USER_ID), any())).thenReturn(cachedOtpData(
                TestFixtures.otpRequest(USER_ID, transactionData), 1L));
        when(secretKeyProvider.getSecretKey(USER_ID)).thenReturn(TestFixtures.validSecretKey());

        OtpException exception = assertThrows(OtpException.class, () -> ocraOtpProvider.validate(request));

        assertEquals("Invalid OTP", exception.getMessage());
    }

    @Test
    void secretKeyProviderFails_throwsOtpExceptionWithInvalidOtpMessage() {

        TestOtpData transactionData = sampleTransactionData();
        TestOtpVerificationRequest request =
                TestFixtures.otpVerificationRequest(USER_ID, transactionData, "123456");

        when(userTransactionManager.getRegisteredTransaction(eq(USER_ID), any())).thenReturn(cachedOtpData(
                TestFixtures.otpRequest(USER_ID, transactionData), 1L));
        when(secretKeyProvider.getSecretKey(USER_ID)).thenThrow(new RuntimeException("secret key failure"));

        OtpException exception = assertThrows(OtpException.class, () -> ocraOtpProvider.validate(request));

        assertEquals("Invalid OTP", exception.getMessage());
    }
}
