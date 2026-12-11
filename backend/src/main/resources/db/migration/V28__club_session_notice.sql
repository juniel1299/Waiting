-- 모임 새 회차 알림: 모임 운영자가 모임 회차를 열면 다른 모임 회원에게 (만들기 요청마다 한 번, 첫 회차를 가리킨다).
alter table notification drop constraint notification_type_check;
alter table notification add constraint notification_type_check
    check (type in ('PROMOTED', 'SESSION_REMINDER', 'CLUB_SESSION', 'MENTION', 'CLUB_APPROVED', 'CLUB_REJECTED', 'FEEDBACK_STATUS', 'ERROR_ALERT'));
alter table notification drop constraint notification_check;
alter table notification add constraint notification_check
    check ((type in ('PROMOTED', 'SESSION_REMINDER', 'CLUB_SESSION') and session_id is not null and post_id is null and club_id is null)
        or (type = 'MENTION' and post_id is not null and session_id is null and club_id is null)
        or (type in ('CLUB_APPROVED', 'CLUB_REJECTED') and club_id is not null and session_id is null and post_id is null)
        or (type = 'FEEDBACK_STATUS' and feedback_id is not null and session_id is null and post_id is null and club_id is null)
        or (type = 'ERROR_ALERT' and error_group_id is not null and session_id is null and post_id is null and club_id is null));
