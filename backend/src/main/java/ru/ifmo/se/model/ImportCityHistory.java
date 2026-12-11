package ru.ifmo.se.model;

import org.hibernate.annotations.Cache;
import org.hibernate.annotations.CacheConcurrencyStrategy;

import jakarta.persistence.Cacheable;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

@Entity
@Cacheable
@Cache(usage = CacheConcurrencyStrategy.READ_WRITE)
@Table(name = "import_city_history")
@Getter
@Setter
@Builder
@AllArgsConstructor
@NoArgsConstructor
public class ImportCityHistory {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Setter(AccessLevel.NONE)
    private int id;

    @Column(name = "file_name")
    private String fileName;

    @Column(name = "object_key")
    private String objectKey;

    @Column(name = "saga_pending")
    private boolean sagaPending;

    @Column(name = "user_login")
    private String userLogin;

    @Column(name = "import_status")
    @Enumerated(EnumType.STRING)
    private ImportStatus importStatus;

    @Column(name = "import_date", insertable = false, updatable = false)
    @Setter(AccessLevel.NONE)
    private java.time.LocalDateTime importDate;

    @Column(name = "imported_rows_count")
    private Integer importedRowsCount;

    @Column(name = "error_msg")
    private String errorMsg;

    public boolean isFileAvailable() {
        return importStatus == ImportStatus.SUCCESS && objectKey != null;
    }
}
