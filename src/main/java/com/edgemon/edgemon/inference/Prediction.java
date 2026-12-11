package com.edgemon.edgemon.inference;

import com.edgemon.edgemon.common.jpa.BaseEntity;
import com.edgemon.edgemon.reading.Reading;
import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@Table(name = "tb_predictions")
@Entity
public class Prediction extends BaseEntity {

    @Column(name = "is_anomaly", nullable = false)
    private Boolean isAnomaly;

    @Column(name = "score", nullable = false)
    private Double score;

    @Column(name = "model_version", nullable = false, length = 50)
    private String modelVersion;

    @OneToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "reading_id", nullable = false, unique = true)
    private Reading reading;

    public Prediction(Boolean isAnomaly, Double score, String modelVersion, Reading reading) {
        this.isAnomaly = isAnomaly;
        this.score = score;
        this.modelVersion = modelVersion;
        this.reading = reading;
    }
}
