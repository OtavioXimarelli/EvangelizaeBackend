package org.evangelizae.api.liturgy.sync;

import org.springframework.data.mongodb.repository.MongoRepository;

public interface RawLiturgySnapshotRepository extends MongoRepository<RawLiturgySnapshot, String> {
}
