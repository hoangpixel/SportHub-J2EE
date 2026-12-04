package com.sporthub.config;

import com.sporthub.service.*;
import com.sporthubrank.persistence.*;
import jakarta.persistence.EntityManager;
import java.util.List;
import javax.sql.DataSource;
import org.springframework.core.env.Environment;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.orm.jpa.JpaTransactionManager;
import org.springframework.transaction.PlatformTransactionManager;

public final class SeasonRuntimePrerequisites {
    private final EntityManager em;

    private SeasonRuntimePrerequisites(EntityManager em) {
        this.em = em;
    }

    public void requireUnit(EntityManager candidate) {
        if (candidate != em)
            throw new IllegalStateException("Season runtime persistence proxy changed");
    }

    public static SeasonRuntimePrerequisites verify(
            Environment env,
            EntityManager em,
            PlatformTransactionManager manager,
            DataSource datasource,
            TournamentRosterGateway roster) {
        if (!"true".equals(env.getProperty("sporthub.rank.seasons.rollout-approved")))
            throw new IllegalStateException(
                    "Season schema/runtime rollout requires separate owner approval");
        if (!(manager instanceof JpaTransactionManager jpa)
                || jpa.getEntityManagerFactory() != em.getEntityManagerFactory()
                || jpa.getDataSource() != datasource)
            throw new IllegalStateException(
                    "Season and Match require the existing single JPA unit/datasource/manager");
        if (!(roster instanceof JdbcTournamentRosterGateway))
            throw new IllegalStateException(
                    "Verified production JDBC roster gateway required; fixture roster forbidden");
        if (!"UTC"
                .equals(
                        String.valueOf(
                                em.getEntityManagerFactory()
                                        .getProperties()
                                        .get("hibernate.jdbc.time_zone"))))
            throw new IllegalStateException("Season UTC JDBC mapping required");
        for (var type :
                List.of(
                        RankSeasonEntity.class,
                        UserSeasonEnrollmentEntity.class,
                        RankSeasonLifecycleAuditEntity.class,
                        UserSeasonRankResultEntity.class,
                        RankSeasonFinalizationAuditEntity.class,
                        RankSeasonVoidAuditEntity.class)) em.getMetamodel().entity(type);
        var jdbc = new JdbcTemplate(datasource);
        int[] checksums = {
            -1525590702,
            -1355795529,
            908248393,
            1823476782,
            289703648,
            2099686859,
            435959082,
            2113765756,
            -1676134145
        };
        var applied =
                jdbc.query(
                        "SELECT version,checksum,success FROM flyway_schema_history WHERE version IS NOT NULL ORDER BY installed_rank",
                        (rs, row) -> new Applied(rs.getString(1), rs.getInt(2), rs.getBoolean(3)));
        if (applied.size() != checksums.length)
            throw new IllegalStateException("Approved V1-V9 Flyway history required");
        for (int i = 0; i < checksums.length; i++)
            if (!Integer.toString(i + 1).equals(applied.get(i).version())
                    || applied.get(i).checksum() != checksums[i]
                    || !applied.get(i).success())
                throw new IllegalStateException("Season migration history/checksum mismatch");
        Integer rosterColumns =
                jdbc.queryForObject(
                        "SELECT COUNT(*) FROM information_schema.columns WHERE table_schema=DATABASE() "
                                + "AND table_name='tournament_team_members' AND column_name IN ('user_id','tournament_team_id')",
                        Integer.class);
        Integer matchColumns =
                jdbc.queryForObject(
                        "SELECT COUNT(*) FROM information_schema.columns WHERE table_schema=DATABASE() "
                                + "AND table_name='matches' AND column_name IN ('rank_season_id','result_sequence','start_version','policy_id')",
                        Integer.class);

        if (!Integer.valueOf(2).equals(rosterColumns) || !Integer.valueOf(4).equals(matchColumns))
            throw new IllegalStateException(
                    "Production roster/provenance dependencies unavailable");
        return new SeasonRuntimePrerequisites(em);
    }

    private record Applied(String version, int checksum, boolean success) {}
}
