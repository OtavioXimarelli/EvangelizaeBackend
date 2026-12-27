package org.evangelizae.api.liturgy.sync;

import java.util.concurrent.TimeUnit;

import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.stereotype.Component;

import com.mongodb.client.model.IndexOptions;
import com.mongodb.client.model.Indexes;

/** Idempotent TTL index: documents expire at expiresAt (already fetchedAt + retention). */
@Component
@ConditionalOnProperty(prefix = "app.liturgy.sync", name = "enabled", havingValue = "true")
class RawSnapshotIndexes implements ApplicationRunner {

    private final MongoTemplate mongoTemplate;

    RawSnapshotIndexes(MongoTemplate mongoTemplate) {
        this.mongoTemplate = mongoTemplate;
    }

    @Override
    public void run(ApplicationArguments args) {
        mongoTemplate.getCollection("liturgy_sync_raw").createIndex(
                Indexes.ascending("expiresAt"),
                new IndexOptions().expireAfter(0L, TimeUnit.SECONDS));
    }
}
