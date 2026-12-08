package dev.r16a.pulse.common.crypto;

import dev.r16a.pulse.monitor.MonitorMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.List;
import java.util.UUID;

/**
 * Re-seals every stored secret that was written under the previous key. Run it after moving
 * PULSE_ENCRYPTION_KEY to PULSE_ENCRYPTION_KEY_PREVIOUS and setting a new current key. Rows are
 * opened with whichever key sealed them and written back with the current key, one row per
 * transaction. Nothing is logged except counts.
 */
@Component
@ConditionalOnProperty(name = "pulse.mode", havingValue = "rekey")
public class RekeyCommand implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(RekeyCommand.class);

    private final SecretBox box;
    private final JdbcClient jdbc;
    private final TransactionTemplate transactions;
    private final ConfigurableApplicationContext context;

    public RekeyCommand(SecretBox box, JdbcClient jdbc, TransactionTemplate transactions,
                        ConfigurableApplicationContext context) {
        this.box = box;
        this.jdbc = jdbc;
        this.transactions = transactions;
        this.context = context;
    }

    @Override
    public void run(ApplicationArguments args) {
        int rekeyed = 0;
        for (Row row : jdbc.sql("select id, secrets_enc, heartbeat_token_enc from monitor")
                .query((rs, n) -> new Row(rs.getObject("id", UUID.class), rs.getString("secrets_enc"),
                        rs.getString("heartbeat_token_enc")))
                .list()) {
            rekeyed += rekeyMonitor(row);
        }
        int channels = 0;
        for (ChannelRow row : jdbc.sql("select id, config_enc from notification_channel")
                .query((rs, n) -> new ChannelRow(rs.getObject("id", UUID.class), rs.getString("config_enc")))
                .list()) {
            channels += rekeyChannel(row);
        }
        log.info("Rekey finished: {} monitor value(s) and {} channel value(s) re-sealed", rekeyed, channels);
        context.close();
        System.exit(0);
    }

    private int rekeyMonitor(Row row) {
        int changed = 0;
        String secrets = row.secretsEnc();
        if (secrets != null && box.needsRekey(secrets)) {
            String plain = box.open(secrets, MonitorMapper.aad(row.id(), MonitorMapper.SECRETS_FIELD));
            String next = box.seal(plain, MonitorMapper.aad(row.id(), MonitorMapper.SECRETS_FIELD));
            transactions.executeWithoutResult(s -> jdbc.sql("update monitor set secrets_enc = :v where id = :id")
                    .param("v", next).param("id", row.id()).update());
            changed++;
        }
        String token = row.tokenEnc();
        if (token != null && box.needsRekey(token)) {
            String plain = box.open(token, MonitorMapper.aad(row.id(), MonitorMapper.TOKEN_FIELD));
            String next = box.seal(plain, MonitorMapper.aad(row.id(), MonitorMapper.TOKEN_FIELD));
            transactions.executeWithoutResult(s -> jdbc.sql("update monitor set heartbeat_token_enc = :v where id = :id")
                    .param("v", next).param("id", row.id()).update());
            changed++;
        }
        return changed;
    }

    private int rekeyChannel(ChannelRow row) {
        if (!box.needsRekey(row.configEnc())) {
            return 0;
        }
        String aad = "notification_channel:" + row.id() + ":config";
        String plain = box.open(row.configEnc(), aad);
        String next = box.seal(plain, aad);
        transactions.executeWithoutResult(s -> jdbc.sql("update notification_channel set config_enc = :v where id = :id")
                .param("v", next).param("id", row.id()).update());
        return 1;
    }

    public record Row(UUID id, String secretsEnc, String tokenEnc) {
    }

    public record ChannelRow(UUID id, String configEnc) {
    }
}
