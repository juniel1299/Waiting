-- 회차 전날 알림: 시작 24시간 안에 든 회차의 확정자에게 신청마다 한 번 (event_key = 'REMINDER:' || 신청 id).
alter table notification drop constraint notification_type_check;
alter table notification add constraint notification_type_check
    check (type in ('PROMOTED', 'SESSION_REMINDER', 'MENTION', 'CLUB_APPROVED', 'CLUB_REJECTED', 'FEEDBACK_STATUS', 'ERROR_ALERT'));
alter table notification drop constraint notification_check;
alter table notification add constraint notification_check
    check ((type in ('PROMOTED', 'SESSION_REMINDER') and session_id is not null and post_id is null and club_id is null)
        or (type = 'MENTION' and post_id is not null and session_id is null and club_id is null)
        or (type in ('CLUB_APPROVED', 'CLUB_REJECTED') and club_id is not null and session_id is null and post_id is null)
        or (type = 'FEEDBACK_STATUS' and feedback_id is not null and session_id is null and post_id is null and club_id is null)
        or (type = 'ERROR_ALERT' and error_group_id is not null and session_id is null and post_id is null and club_id is null));
