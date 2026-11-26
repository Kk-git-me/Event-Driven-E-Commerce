package com.ecommerce.notification.web;

import com.ecommerce.notification.domain.NotificationEntity;
import com.ecommerce.notification.service.NotificationService;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/notifications")
public class NotificationController {

    private final NotificationService notificationService;

    public NotificationController(NotificationService notificationService) {
        this.notificationService = notificationService;
    }

    @GetMapping("/recipient/{recipient}")
    public ResponseEntity<List<NotificationEntity>> getNotifications(@PathVariable String recipient) {
        return ResponseEntity.ok(notificationService.getNotificationsForRecipient(recipient));
    }
}
