package com.thang.nihongo.notification_service.broadcast;

import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.*;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.http.HttpStatus;
import java.time.Instant;
import java.util.List;

@RestController @RequestMapping("/api/notification") @RequiredArgsConstructor
public class BroadcastController {
    private final BroadcastRepository repository;
    private final BroadcastSocketPublisher socketPublisher;
    // Every open page reloads the newest notices on load, tab focus and realtime reconnect, while notices only change
    // when someone sends one. The first page per audience set (at most 3 sets) is kept in memory and dropped on every
    // send from this instance; the TTL bounds staleness if notices are ever written elsewhere.
    static final long FIRST_PAGE_TTL_MS = 60_000;
    private record CachedPage(Page<Notice> page, long loadedAt) {}
    private final java.util.Map<List<String>, CachedPage> firstPages = new java.util.HashMap<>();
    private long generation;
    public record Input(@NotBlank @Size(max=160) String title,
                        @NotBlank @Size(max=4000) String content,
                        @NotNull @Pattern(regexp="ALL|STAFF|USER") String audience) {}
    public record StaffInput(@NotBlank @Size(max=160) String title,
                             @NotBlank @Size(max=4000) String content) {}
    public record Notice(Long id, String title, String content, String audience, Instant createdAt) {
        static Notice from(Broadcast b) { return new Notice(b.getId(), b.getTitle(), b.getContent(), b.getAudience(), b.getCreatedAt()); }
    }
    @PostMapping("/admin/broadcasts") @PreAuthorize("hasRole('ADMIN')")
    @ResponseStatus(HttpStatus.CREATED)
    public Notice send(@AuthenticationPrincipal Jwt jwt, @Valid @RequestBody Input input) {
        return save(jwt.getSubject(), input.title(), input.content(), input.audience());
    }
    @PostMapping("/staff/broadcasts") @PreAuthorize("hasAnyRole('ADMIN','STAFF')")
    @ResponseStatus(HttpStatus.CREATED)
    public Notice sendToUsers(@AuthenticationPrincipal Jwt jwt, @Valid @RequestBody StaffInput input) {
        return save(jwt.getSubject(), input.title(), input.content(), "USER");
    }
    @GetMapping("/staff/broadcasts") @PreAuthorize("hasAnyRole('ADMIN','STAFF')")
    public Page<Notice> sentByStaff(@AuthenticationPrincipal Jwt jwt, @RequestParam(defaultValue="0") int page) {
        if (page < 0) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Trang không hợp lệ");
        return repository.findByActor(jwt.getSubject(), pageRequest(page)).map(Notice::from);
    }
    private Notice save(String actor, String title, String content, String audience) {
        var b = new Broadcast();
        b.setTitle(title.trim()); b.setContent(content.trim());
        b.setAudience(audience); b.setActor(actor); b.setCreatedAt(Instant.now());
        var notice = Notice.from(repository.save(b));
        synchronized (firstPages) { generation++; firstPages.clear(); }
        socketPublisher.publish(notice);
        return notice;
    }
    @GetMapping("/broadcasts") @PreAuthorize("hasAnyRole('ADMIN','STAFF','USER')")
    public Page<Notice> list(Authentication auth, @RequestParam(defaultValue="0") int page) {
        if (page < 0) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Trang không hợp lệ");
        var authorities = auth.getAuthorities().stream().map(a -> a.getAuthority()).toList();
        var audiences = authorities.contains("ROLE_ADMIN") ? List.of("ALL", "STAFF", "USER")
                : java.util.stream.Stream.of("ALL", "STAFF", "USER")
                    .filter(a -> a.equals("ALL") || authorities.contains("ROLE_" + a)).toList();
        if (page != 0) return repository.findByAudienceIn(audiences, pageRequest(page)).map(Notice::from);
        long now = System.currentTimeMillis(), seen;
        synchronized (firstPages) {
            var cached = firstPages.get(audiences);
            if (cached != null && now - cached.loadedAt() < FIRST_PAGE_TTL_MS) return cached.page();
            seen = generation;
        }
        var loaded = repository.findByAudienceIn(audiences, pageRequest(0)).map(Notice::from);
        // A notice sent while this query ran must not be hidden behind an older cached page.
        synchronized (firstPages) { if (seen == generation) firstPages.put(audiences, new CachedPage(loaded, now)); }
        return loaded;
    }
    private PageRequest pageRequest(int page) { return PageRequest.of(page, 20, Sort.by(Sort.Direction.DESC, "createdAt", "id")); }
}
