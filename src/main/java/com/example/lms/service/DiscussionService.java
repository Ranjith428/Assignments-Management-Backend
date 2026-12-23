package com.example.lms.service;

import com.example.lms.dto.DiscussionDto.*;
import com.example.lms.entity.*;
import com.example.lms.exception.ApiException;
import com.example.lms.repository.*;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.util.*;

@Service @RequiredArgsConstructor @Transactional
public class DiscussionService {
    private final DiscussionRepository discussions;
    private final DiscussionMessageRepository messages;
    private final UserRepository users;

    private record Viewer(User user, Long companyId, String group) {
        boolean canManage() { return !group.equals("LEARNER"); }

        boolean canSee(DiscussionEntity d) {
            return d.getCompanyId().equals(companyId) && (group.equals("ADMIN")
                    || d.getAudiences().contains(group) || d.getCreatedBy().equals(user.getId()));
        }
    }

    private Viewer viewer(Long userId) {
        User u = users.findById(userId)
                .orElseThrow(() -> new ApiException("Authentication is required.", HttpStatus.UNAUTHORIZED));
        String role = u.getRole() == null ? "" : u.getRole().trim().toUpperCase(Locale.ROOT);
        boolean owner = u.getCompanyAdminId() == null && !role.equals("LEARNER");
        String group = owner || role.equals("ADMIN") ? "ADMIN"
                : role.equals("INSTRUCTOR") ? "INSTRUCTOR" : "LEARNER";
        return new Viewer(u, u.getCompanyAdminId() == null ? u.getId() : u.getCompanyAdminId(), group);
    }

    private DiscussionEntity visible(Viewer v, Long id) {
        return discussions.findById(id).filter(v::canSee)
                .orElseThrow(() -> new ApiException("This discussion is no longer available.", HttpStatus.NOT_FOUND));
    }

    private void requireManager(Viewer v) {
        if (!v.canManage()) throw new ApiException("You do not have permission.", HttpStatus.FORBIDDEN);
    }

    public ListResponse list(Long userId) {
        Viewer v = viewer(userId);
        return new ListResponse(v.canManage(), discussions.findByCompanyIdOrderByCreatedAtDesc(v.companyId())
                .stream().filter(v::canSee).map(this::toItem).toList());
    }

    public Item save(Long userId, Long id, Request request) {
        Viewer v = viewer(userId);
        requireManager(v);
        DiscussionEntity d = id == null ? new DiscussionEntity() : visible(v, id);
        if (id == null) {
            d.setCompanyId(v.companyId());
            d.setCreatedBy(userId);
        }
        d.setSubject(request.subject().trim());
        d.setDescription(request.description().trim());
        d.setAudiences(new HashSet<>(request.audiences()));
        return toItem(discussions.save(d));
    }

    public void delete(Long userId, Long id) {
        Viewer v = viewer(userId);
        requireManager(v);
        DiscussionEntity d = visible(v, id);
        messages.deleteByDiscussionId(id);
        discussions.delete(d);
    }

    public List<Message> messages(Long userId, Long id) {
        visible(viewer(userId), id);
        return messages.findByDiscussionIdOrderByIdAsc(id).stream().map(this::toMessage).toList();
    }

    public Message send(Long userId, Long id, MessageRequest request) {
        Viewer v = viewer(userId);
        visible(v, id);
        DiscussionMessageEntity m = new DiscussionMessageEntity();
        m.setDiscussionId(id);
        m.setAuthorName(v.user().getFirstName() + " " + v.user().getLastName());
        m.setBody(request.body().trim());
        return toMessage(messages.save(m));
    }

    private Item toItem(DiscussionEntity d) {
        return new Item(d.getId(), d.getSubject(), d.getDescription(), new TreeSet<>(d.getAudiences()),
                messages.countByDiscussionId(d.getId()));
    }

    private Message toMessage(DiscussionMessageEntity m) {
        return new Message(m.getId(), m.getAuthorName(), m.getBody(), m.getCreatedAt());
    }
}
