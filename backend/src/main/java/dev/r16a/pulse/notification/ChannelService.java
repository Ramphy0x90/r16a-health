package dev.r16a.pulse.notification;

import dev.r16a.pulse.common.crypto.SecretBox;
import dev.r16a.pulse.common.error.ApiException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.ObjectMapper;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;
import java.util.regex.Pattern;

@Service
public class ChannelService {

    private static final Pattern BOT_TOKEN = Pattern.compile("^\\d{5,20}:[A-Za-z0-9_-]{20,100}$");
    private static final Pattern CHAT_ID = Pattern.compile("^(-?\\d{1,20}|@[A-Za-z][A-Za-z0-9_]{4,31})$");
    private static final Pattern EMAIL = Pattern.compile("^[^\\s@]{1,64}@[^\\s@]{1,190}\\.[^\\s@]{2,24}$");

    /** Everything the sender needs, with the secret already opened. */
    public record Target(UUID channelId, UUID userId, Channel.Type type, ChannelSecret secret) {
    }

    public record ChannelRequest(
            String name,
            Channel.Type type,
            Boolean enabled,
            String botToken,
            String chatId,
            List<String> recipients) {
        @Override
        public String toString() {
            return "ChannelRequest[name=" + name + ", type=" + type + ", secrets=[redacted]]";
        }
    }

    public record ChannelView(
            String id,
            String name,
            Channel.Type type,
            boolean enabled,
            boolean hasBotToken,
            String chatIdHint,
            int recipientCount,
            List<String> recipientsMasked,
            Instant updatedAt) {
    }

    public record DeliveryView(String event, String subject, String status, int attempts, String lastError,
                               Instant createdAt, Instant sentAt) {
    }

    private final ChannelRepository channels;
    private final SecretBox box;
    private final ObjectMapper mapper;
    private final NotificationSender sender;
    private final JdbcClient jdbc;

    public ChannelService(ChannelRepository channels, SecretBox box, ObjectMapper mapper,
                          NotificationSender sender, JdbcClient jdbc) {
        this.channels = channels;
        this.box = box;
        this.mapper = mapper;
        this.sender = sender;
        this.jdbc = jdbc;
    }

    @Transactional(readOnly = true)
    public List<ChannelView> list(UUID userId) {
        return channels.findByUserIdOrderByNameAsc(userId).stream().map(this::view).toList();
    }

    public boolean emailAvailable() {
        return sender.emailAvailable();
    }

    @Transactional
    public ChannelView create(UUID userId, ChannelRequest req) {
        Channel channel = new Channel(UUID.randomUUID(), userId, Instant.now());
        channel.setName(requireName(req.name()));
        channel.setType(requireType(req.type()));
        channel.setEnabled(req.enabled() == null || req.enabled());
        channel.setConfigEnc(seal(channel.getId(), validatedSecret(channel.getType(), req, null)));
        channels.saveAndFlush(channel);
        return view(channel);
    }

    @Transactional
    public ChannelView update(UUID userId, UUID id, ChannelRequest req) {
        Channel channel = owned(userId, id);
        Channel.Type type = req.type() == null ? channel.getType() : req.type();
        if (type != channel.getType()) {
            throw ApiException.badRequest("A channel keeps its type. Create a new channel for the other kind.");
        }
        ChannelSecret previous = open(channel);
        channel.setName(requireName(req.name() == null ? channel.getName() : req.name()));
        channel.setEnabled(req.enabled() == null || req.enabled());
        channel.setConfigEnc(seal(channel.getId(), validatedSecret(type, req, previous)));
        channel.setUpdatedAt(Instant.now());
        return view(channel);
    }

    @Transactional
    public void delete(UUID userId, UUID id) {
        channels.delete(owned(userId, id));
    }

    /** Sends a test message now and reports the outcome. Nothing is queued, so the log stays clean. */
    public String test(UUID userId, UUID id) {
        Optional<Target> target = target(userId, id);
        if (target.isEmpty()) {
            throw ApiException.notFound();
        }
        NotificationMessages.Message message = NotificationMessages.test(channelName(userId, id));
        try {
            send(target.get(), message.subject(), message.text());
            return "Sent. Check the channel for the test message.";
        } catch (NotificationSender.SendFailure e) {
            throw ApiException.badRequest(e.getMessage());
        }
    }

    @Transactional(readOnly = true)
    public List<DeliveryView> deliveries(UUID userId, UUID id) {
        owned(userId, id);
        return jdbc.sql("""
                        select event, subject, status, attempts, last_error, created_at, sent_at
                        from notification_outbox where channel_id = :id and user_id = :user
                        order by created_at desc limit 50
                        """)
                .param("id", id)
                .param("user", userId)
                .query((rs, n) -> new DeliveryView(rs.getString("event"), rs.getString("subject"), rs.getString("status"),
                        rs.getInt("attempts"), rs.getString("last_error"),
                        rs.getTimestamp("created_at").toInstant(),
                        rs.getTimestamp("sent_at") == null ? null : rs.getTimestamp("sent_at").toInstant()))
                .list();
    }

    /** Loads a channel for sending. Empty when it was deleted or disabled since the message was queued. */
    public Optional<Target> target(UUID userId, UUID channelId) {
        return channels.findByIdAndUserId(channelId, userId)
                .filter(Channel::isEnabled)
                .map(c -> new Target(c.getId(), c.getUserId(), c.getType(), open(c)));
    }

    void send(Target target, String subject, String text) {
        if (target.type() == Channel.Type.TELEGRAM) {
            String html = "<b>" + MessageFormatter.escape(subject) + "</b>\n" + MessageFormatter.escape(text);
            sender.telegram(target.secret().botToken(), target.secret().chatId(), html);
        } else {
            sender.email(target.secret().recipients(), subject, text);
        }
    }

    private String channelName(UUID userId, UUID id) {
        return channels.findByIdAndUserId(id, userId).map(Channel::getName).orElse("channel");
    }

    ChannelSecret open(Channel channel) {
        return mapper.readValue(box.open(channel.getConfigEnc(), aad(channel.getId())), ChannelSecret.class);
    }

    private String seal(UUID id, ChannelSecret secret) {
        return box.seal(mapper.writeValueAsString(secret), aad(id));
    }

    private static String aad(UUID id) {
        return "notification_channel:" + id + ":config";
    }

    private ChannelSecret validatedSecret(Channel.Type type, ChannelRequest req, ChannelSecret previous) {
        if (type == Channel.Type.TELEGRAM) {
            String token = req.botToken();
            if (token == null || token.isBlank()) {
                token = previous == null ? null : previous.botToken();
            }
            if (token == null || !BOT_TOKEN.matcher(token.trim()).matches()) {
                throw ApiException.badRequest("The bot token does not look right. Copy the whole token from BotFather.");
            }
            String chat = req.chatId() == null || req.chatId().isBlank()
                    ? (previous == null ? null : previous.chatId())
                    : req.chatId().trim();
            if (chat == null || !CHAT_ID.matcher(chat).matches()) {
                throw ApiException.badRequest("The chat id must be a number such as -1001234567890, or a @channelname.");
            }
            return new ChannelSecret(token.trim(), chat, null);
        }
        if (!sender.emailAvailable()) {
            throw ApiException.badRequest("Email is not set up on this server. Ask the operator to set PULSE_RESEND_API_KEY and PULSE_MAIL_FROM.");
        }
        if (req.recipients() == null && previous != null && previous.recipients() != null) {
            return new ChannelSecret(null, null, previous.recipients());
        }
        List<String> recipients = new ArrayList<>();
        if (req.recipients() != null) {
            for (String raw : req.recipients()) {
                String address = raw == null ? "" : raw.trim().toLowerCase(Locale.ROOT);
                if (address.isEmpty()) {
                    continue;
                }
                if (!EMAIL.matcher(address).matches()) {
                    throw ApiException.badRequest("One of the email addresses is not valid.");
                }
                recipients.add(address);
            }
        }
        if (recipients.isEmpty()) {
            throw ApiException.badRequest("Add at least one recipient address.");
        }
        if (recipients.size() > 10) {
            throw ApiException.badRequest("An email channel can have at most 10 recipients.");
        }
        return new ChannelSecret(null, null, recipients.stream().distinct().toList());
    }

    private ChannelView view(Channel c) {
        ChannelSecret s = open(c);
        List<String> masked = new ArrayList<>();
        if (s.recipients() != null) {
            for (String address : s.recipients()) {
                int at = address.indexOf('@');
                masked.add(address.charAt(0) + "***" + address.substring(at));
            }
        }
        String hint = s.chatId() == null ? null : "…" + s.chatId().substring(Math.max(0, s.chatId().length() - 4));
        return new ChannelView(c.getId().toString(), c.getName(), c.getType(), c.isEnabled(),
                s.botToken() != null, hint,
                s.recipients() == null ? 0 : s.recipients().size(), masked, c.getUpdatedAt());
    }

    Channel owned(UUID userId, UUID id) {
        return channels.findByIdAndUserId(id, userId).orElseThrow(ApiException::notFound);
    }

    private static String requireName(String name) {
        String trimmed = name == null ? "" : name.trim();
        if (trimmed.isEmpty() || trimmed.length() > 80) {
            throw ApiException.badRequest("Give the channel a name of up to 80 characters.");
        }
        return trimmed;
    }

    private static Channel.Type requireType(Channel.Type type) {
        if (type == null) {
            throw ApiException.badRequest("Choose TELEGRAM or EMAIL.");
        }
        return type;
    }
}
