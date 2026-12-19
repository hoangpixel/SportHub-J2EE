package com.sporthub.config;

import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.springframework.jdbc.core.JdbcTemplate;

public final class VenueOperationsSchemaVerifier {
    private VenueOperationsSchemaVerifier() {}

    static final String COLUMNS =
            """
        SELECT CONCAT(TABLE_NAME,'.',COLUMN_NAME,' ',COLUMN_TYPE,' ',IS_NULLABLE,' ',
                      COALESCE(COLUMN_DEFAULT,'-'),' ',IF(EXTRA='', '-', EXTRA))
        FROM information_schema.COLUMNS WHERE TABLE_SCHEMA=DATABASE()
        """;

    static final String FOREIGN_KEYS =
            """
        SELECT CONCAT(k.TABLE_NAME,'.',MIN(k.COLUMN_NAME),' ',MIN(k.REFERENCED_TABLE_NAME),'.',MIN(k.REFERENCED_COLUMN_NAME))
        FROM information_schema.KEY_COLUMN_USAGE k
        JOIN information_schema.REFERENTIAL_CONSTRAINTS r USING (CONSTRAINT_SCHEMA,TABLE_NAME,CONSTRAINT_NAME)
        WHERE k.TABLE_SCHEMA=DATABASE() AND k.REFERENCED_TABLE_SCHEMA=DATABASE()
          AND r.UPDATE_RULE IN ('RESTRICT','NO ACTION') AND r.DELETE_RULE IN ('RESTRICT','NO ACTION')
        GROUP BY k.TABLE_NAME,k.CONSTRAINT_NAME
        HAVING COUNT(*)=1
        """;

    static final String INDEXES =
            """
        SELECT CONCAT(TABLE_NAME,' ',CASE WHEN INDEX_NAME='PRIMARY' THEN 'primary'
                      WHEN NON_UNIQUE=0 THEN 'unique' ELSE 'index' END,' ',
                      GROUP_CONCAT(COLUMN_NAME ORDER BY SEQ_IN_INDEX SEPARATOR ','))
        FROM information_schema.STATISTICS WHERE TABLE_SCHEMA=DATABASE()
        GROUP BY TABLE_NAME,INDEX_NAME,NON_UNIQUE
        HAVING COUNT(SUB_PART)=0 AND COUNT(EXPRESSION)=0 AND MIN(IS_VISIBLE)='YES' AND MIN(INDEX_TYPE)='BTREE'
        """;

    static final String EXPRESSIONS =
            """
        SELECT CONCAT(TABLE_NAME,'.',COLUMN_NAME) AS subject, GENERATION_EXPRESSION AS expression_text
        FROM information_schema.COLUMNS WHERE TABLE_SCHEMA=DATABASE() AND GENERATION_EXPRESSION<>''
          AND TABLE_NAME IN ('owner_staff_contracts','support_contact_grants')
        UNION ALL
        SELECT t.TABLE_NAME,c.CHECK_CLAUSE FROM information_schema.TABLE_CONSTRAINTS t
        JOIN information_schema.CHECK_CONSTRAINTS c USING (CONSTRAINT_SCHEMA,CONSTRAINT_NAME)
        WHERE t.CONSTRAINT_SCHEMA=DATABASE() AND t.CONSTRAINT_TYPE='CHECK' AND t.ENFORCED='YES'
          AND t.TABLE_NAME IN ('owner_staff_contracts','owner_platform_contracts','platform_plans')
        """;

    public static void verify(JdbcTemplate jdbc) {
        requireAll(jdbc.queryForList(COLUMNS, String.class), EXPECTED_COLUMNS);
        requireAll(jdbc.queryForList(FOREIGN_KEYS, String.class), EXPECTED_FOREIGN_KEYS);
        var indexes = jdbc.queryForList(INDEXES, String.class);
        requireAll(indexes, EXPECTED_INDEXES);
        if (indexes.contains("support_contact_grants unique operator_id,customer_id")) {
            throw new IllegalStateException(
                    "Obsolete support contact uniqueness is still installed");
        }
        var expressions =
                jdbc.query(
                        EXPRESSIONS,
                        (rs, i) ->
                                rs.getString(1)
                                        + " "
                                        + WorkflowSqlExpression.normalize(rs.getString(2)));
        for (String entry : EXPECTED_EXPRESSIONS.lines().toList()) {
            String[] parts = entry.split(" ", 2);
            String normalized = parts[0] + " " + WorkflowSqlExpression.normalize(parts[1]);
            if (!expressions.contains(normalized))
                throw new IllegalStateException("Missing V15 expression: " + entry);
        }
    }

    private static void requireAll(List<String> installed, String expected) {
        Set<String> missing = new HashSet<>(expected.lines().toList());
        missing.removeAll(installed);
        if (!missing.isEmpty()) throw new IllegalStateException("Missing V15 metadata: " + missing);
    }

    static final String EXPECTED_EXPRESSIONS =
            """
        owner_staff_contracts.active_staff_id CASE WHEN status='ACTIVE' THEN staff_user_id ELSE NULL END
        support_contact_grants.grant_scope_key CONCAT(COALESCE(venue_id,0),':',COALESCE(tournament_id,0),':',COALESCE(staff_contract_id,0))
        owner_staff_contracts start_at < end_at
        owner_staff_contracts owner_user_id <> staff_user_id
        platform_plans (max_venues IS NULL OR max_venues>=0) AND (max_staff IS NULL OR max_staff>=0)
        owner_platform_contracts (max_venues IS NULL OR max_venues>=0) AND (max_staff IS NULL OR max_staff>=0)
        """;

    static final String EXPECTED_COLUMNS =
            """
        open_play_sessions.id bigint NO - auto_increment
        open_play_sessions.booking_id bigint NO - -
        open_play_sessions.court_id bigint NO - -
        open_play_sessions.title varchar(150) NO - -
        open_play_sessions.description varchar(500) YES - -
        open_play_sessions.level varchar(30) NO - -
        open_play_sessions.capacity int NO - -
        open_play_sessions.start_at datetime(6) NO - -
        open_play_sessions.end_at datetime(6) NO - -
        open_play_sessions.join_deadline datetime(6) NO - -
        booking_participants.booking_id bigint NO - -
        booking_participants.user_id bigint NO - -
        booking_participants.joined_at datetime(6) NO - -
        platform_plans.id bigint NO - auto_increment
        platform_plans.code varchar(40) NO - -
        platform_plans.name varchar(150) NO - -
        platform_plans.fee_amount decimal(18,2) NO - -
        platform_plans.billing_cycle varchar(10) NO - -
        platform_plans.currency char(3) NO - -
        platform_plans.is_active tinyint(1) NO 1 -
        owner_platform_contracts.id bigint NO - auto_increment
        owner_platform_contracts.owner_user_id bigint NO - -
        owner_platform_contracts.plan_id bigint NO - -
        owner_platform_contracts.term_start_at datetime(6) NO - -
        owner_platform_contracts.term_end_at datetime(6) NO - -
        owner_platform_contracts.agreed_fee decimal(18,2) NO - -
        owner_platform_contracts.currency char(3) NO - -
        owner_platform_contracts.billing_cycle varchar(10) NO - -
        owner_platform_contracts.status varchar(24) NO - -
        owner_platform_contracts.owner_accepted_at datetime(6) NO - -
        owner_platform_contracts.approved_by_admin_id bigint YES - -
        owner_platform_contracts.admin_approved_at datetime(6) YES - -
        platform_invoices.id bigint NO - auto_increment
        platform_invoices.contract_id bigint NO - -
        platform_invoices.period_start_at datetime(6) NO - -
        platform_invoices.period_end_at datetime(6) NO - -
        platform_invoices.amount_due decimal(18,2) NO - -
        platform_invoices.status varchar(20) NO - -
        platform_payments.id bigint NO - auto_increment
        platform_payments.invoice_id bigint NO - -
        platform_payments.amount decimal(18,2) NO - -
        platform_payments.currency char(3) NO - -
        platform_payments.provider_ref varchar(100) NO - -
        platform_payments.verified_by bigint NO - -
        platform_payments.verified_at datetime(6) NO - -
        owner_staff_contracts.id bigint NO - auto_increment
        owner_staff_contracts.owner_user_id bigint NO - -
        owner_staff_contracts.staff_user_id bigint NO - -
        owner_staff_contracts.start_at datetime(6) NO - -
        owner_staff_contracts.end_at datetime(6) NO - -
        owner_staff_contracts.agreed_rate decimal(18,2) NO - -
        owner_staff_contracts.currency char(3) NO - -
        owner_staff_contracts.terms varchar(2000) NO - -
        owner_staff_contracts.status varchar(20) NO - -
        owner_staff_contracts.owner_signed_at datetime(6) NO - -
        owner_staff_contracts.staff_signed_at datetime(6) YES - -
        owner_staff_contracts.terminated_at datetime(6) YES - -
        owner_staff_contracts.active_staff_id bigint YES - VIRTUAL GENERATED
        venue_staff_assignments.staff_contract_id bigint YES - -
        support_contact_grants.staff_contract_id bigint YES - -
        support_contact_grants.grant_scope_key varchar(64) YES - VIRTUAL GENERATED
        staff_payroll_periods.id bigint NO - auto_increment
        staff_payroll_periods.staff_contract_id bigint NO - -
        staff_payroll_periods.period_start_at datetime(6) NO - -
        staff_payroll_periods.period_end_at datetime(6) NO - -
        staff_payroll_periods.gross_amount decimal(18,2) NO - -
        staff_payroll_periods.adjustment_amount decimal(18,2) NO - -
        staff_payroll_periods.net_amount decimal(18,2) NO - -
        staff_payroll_periods.due_at datetime(6) NO - -
        staff_payroll_periods.finalized_by bigint NO - -
        staff_payroll_periods.finalized_at datetime(6) NO - -
        staff_salary_payments.id bigint NO - auto_increment
        staff_salary_payments.payroll_period_id bigint NO - -
        staff_salary_payments.amount decimal(18,2) NO - -
        staff_salary_payments.external_ref varchar(100) NO - -
        staff_salary_payments.verified_by bigint NO - -
        staff_salary_payments.verified_at datetime(6) NO - -
        platform_plans.terms text YES - -
        platform_plans.terms_version varchar(40) YES - -
        platform_plans.terms_hash char(64) YES - -
        platform_plans.max_venues int YES - -
        platform_plans.max_staff int YES - -
        owner_platform_contracts.terms_snapshot text YES - -
        owner_platform_contracts.terms_version varchar(40) YES - -
        owner_platform_contracts.terms_hash char(64) YES - -
        owner_platform_contracts.terms_accepted_at datetime(6) YES - -
        owner_platform_contracts.max_venues int YES - -
        owner_platform_contracts.max_staff int YES - -
        tournaments.format_options text YES - -
        tournaments.cancellation_reason varchar(500) YES - -
        tournament_rounds.group_name varchar(30) YES - -
        tournament_teams.draw_lot int YES - -
        matches.loser_next_match_id bigint YES - -
        matches.loser_next_match_slot varchar(20) YES - -
        matches.is_third_place tinyint(1) NO 0 -
        matches.competitive_score text YES - -
        matches.result_kind varchar(30) YES - -
        matches.result_reason varchar(500) YES - -
        matches.forfeiting_team_id bigint YES - -
        matches.rating_policy varchar(50) YES - -
        """;

    static final String EXPECTED_FOREIGN_KEYS =
            """
        open_play_sessions.booking_id bookings.id
        open_play_sessions.court_id courts.id
        booking_participants.booking_id bookings.id
        booking_participants.user_id users.id
        owner_platform_contracts.owner_user_id users.id
        owner_platform_contracts.plan_id platform_plans.id
        owner_platform_contracts.approved_by_admin_id users.id
        platform_invoices.contract_id owner_platform_contracts.id
        platform_payments.invoice_id platform_invoices.id
        platform_payments.verified_by users.id
        owner_staff_contracts.owner_user_id users.id
        owner_staff_contracts.staff_user_id users.id
        venue_staff_assignments.staff_contract_id owner_staff_contracts.id
        support_contact_grants.staff_contract_id owner_staff_contracts.id
        staff_payroll_periods.staff_contract_id owner_staff_contracts.id
        staff_payroll_periods.finalized_by users.id
        staff_salary_payments.payroll_period_id staff_payroll_periods.id
        staff_salary_payments.verified_by users.id
        matches.loser_next_match_id matches.id
        matches.forfeiting_team_id tournament_teams.id
        """;

    static final String EXPECTED_INDEXES =
            """
        open_play_sessions primary id
        open_play_sessions unique booking_id
        open_play_sessions index start_at,id
        booking_participants primary booking_id,user_id
        platform_plans primary id
        platform_plans unique code
        owner_platform_contracts primary id
        owner_platform_contracts index owner_user_id,status,term_start_at,term_end_at
        platform_invoices primary id
        platform_invoices unique contract_id,period_start_at
        platform_payments primary id
        platform_payments unique invoice_id
        platform_payments unique provider_ref
        owner_staff_contracts primary id
        owner_staff_contracts unique active_staff_id
        owner_staff_contracts index staff_user_id,status,start_at,end_at
        support_contact_grants unique operator_id,customer_id,grant_scope_key
        staff_payroll_periods primary id
        staff_payroll_periods unique staff_contract_id,period_start_at
        staff_salary_payments primary id
        staff_salary_payments unique external_ref
        """;
}
