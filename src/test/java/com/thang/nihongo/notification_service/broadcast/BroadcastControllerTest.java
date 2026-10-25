package com.thang.nihongo.notification_service.broadcast;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.jwt.Jwt;
import java.util.List;
import static org.mockito.Mockito.*;
import static org.junit.jupiter.api.Assertions.*;

class BroadcastControllerTest {
    final BroadcastRepository repository = mock(BroadcastRepository.class);
    final BroadcastSocketPublisher publisher = mock(BroadcastSocketPublisher.class);
    final BroadcastController controller = new BroadcastController(repository, publisher);
    @ParameterizedTest @CsvSource({"STAFF,STAFF", "USER,USER"})
    void recipientOnlySeesOwnAudienceAndAll(String role, String expected) {
        when(repository.findByAudienceIn(anyCollection(), any(Pageable.class))).thenReturn(Page.empty());
        var auth = new UsernamePasswordAuthenticationToken("recipient", "", List.of(new SimpleGrantedAuthority("ROLE_" + role)));
        controller.list(auth, 0);
        verify(repository).findByAudienceIn(eq(List.of("ALL", expected)), any(Pageable.class));
    }
    @Test void adminSeesAllAudiences() {
        when(repository.findByAudienceIn(anyCollection(), any(Pageable.class))).thenReturn(Page.empty());
        controller.list(new UsernamePasswordAuthenticationToken("admin", "", List.of(new SimpleGrantedAuthority("ROLE_ADMIN"))), 0);
        verify(repository).findByAudienceIn(eq(List.of("ALL", "STAFF", "USER")), any(Pageable.class));
    }
    @Test void persistsMessageAndAuthenticatedSender() {
        when(repository.save(any())).thenAnswer(invocation -> { Broadcast b = invocation.getArgument(0); b.setId(1L); return b; });
        var jwt = Jwt.withTokenValue("test").header("alg", "none").subject("admin-id").build();
        var notice = controller.send(jwt, new BroadcastController.Input(" Tiêu đề ", " Nội dung ", "ALL"));
        assertEquals("Tiêu đề", notice.title()); assertEquals("Nội dung", notice.content());
        verify(repository).save(argThat(b -> b.getActor().equals("admin-id") && b.getCreatedAt() != null));
        verify(publisher).publish(notice);
    }
    @Test void staffMessagesAlwaysTargetUsers() {
        when(repository.save(any())).thenAnswer(invocation -> { Broadcast b = invocation.getArgument(0); b.setId(2L); return b; });
        var jwt = Jwt.withTokenValue("test").header("alg", "none").subject("staff-id").build();
        var notice = controller.sendToUsers(jwt, new BroadcastController.StaffInput(" Lịch học ", " Nội dung "));
        assertEquals("USER", notice.audience());
        verify(repository).save(argThat(b -> b.getAudience().equals("USER") && b.getActor().equals("staff-id")));
    }
    @Test void staffHistoryOnlyLoadsMessagesFromCurrentAccount() {
        when(repository.findByActor(anyString(), any(Pageable.class))).thenReturn(Page.empty());
        var jwt = Jwt.withTokenValue("test").header("alg", "none").subject("staff-id").build();
        controller.sentByStaff(jwt, 0);
        verify(repository).findByActor(eq("staff-id"), any(Pageable.class));
    }
    @Test void firstPageIsServedFromMemoryUntilANewNoticeIsSent() {
        when(repository.findByAudienceIn(anyCollection(), any(Pageable.class))).thenReturn(Page.empty());
        when(repository.save(any())).thenAnswer(invocation -> { Broadcast b = invocation.getArgument(0); b.setId(3L); return b; });
        var user = new UsernamePasswordAuthenticationToken("user", "", List.of(new SimpleGrantedAuthority("ROLE_USER")));
        var staff = new UsernamePasswordAuthenticationToken("staff", "", List.of(new SimpleGrantedAuthority("ROLE_STAFF")));
        controller.list(user, 0); controller.list(user, 0); controller.list(staff, 0);
        verify(repository, times(2)).findByAudienceIn(anyCollection(), any(Pageable.class));
        controller.list(user, 1);
        verify(repository, times(3)).findByAudienceIn(anyCollection(), any(Pageable.class));
        var jwt = Jwt.withTokenValue("test").header("alg", "none").subject("staff-id").build();
        controller.sendToUsers(jwt, new BroadcastController.StaffInput("Mới", "Nội dung"));
        controller.list(user, 0);
        verify(repository, times(4)).findByAudienceIn(anyCollection(), any(Pageable.class));
    }
    @Test void rejectsNegativePage() {
        assertThrows(org.springframework.web.server.ResponseStatusException.class, () -> controller.list(new UsernamePasswordAuthenticationToken("user", ""), -1));
        verifyNoInteractions(repository);
    }
}
