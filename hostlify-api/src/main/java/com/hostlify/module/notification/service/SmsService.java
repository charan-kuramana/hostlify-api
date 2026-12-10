package com.hostlify.module.notification.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

@Service
public class SmsService {

    private static final Logger log = LoggerFactory.getLogger(SmsService.class);

    @Value("${app.notification.skip-sms:true}")
    private boolean skipSms;

    public void sendSms(String mobile, String message) {
        if (skipSms) {
            log.debug("SMS disabled; not sending to {}", mask(mobile));
            return;
        }
        // In production: POST to MSG91 API with DLT template
        // msg91Client.send(mobile, message);
        log.warn("SMS provider not configured; message to {} not sent", mask(mobile));
    }

    private static String mask(String mobile) {
        return mobile == null || mobile.length() < 4 ? "****" : "******" + mobile.substring(mobile.length() - 4);
    }
}
