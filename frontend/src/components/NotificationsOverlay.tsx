import { NotificationItem } from '../api';
import { formatLocalTime } from '../time';

interface NotificationsOverlayProps {
  open: boolean;
  notifications: NotificationItem[];
  unreadCount: number;
  toast: NotificationItem | null;
  onCloseDrawer: () => void;
  onDismissToast: () => void;
  onSelectNotification: (item: NotificationItem) => void;
  onMarkAllRead: () => void;
}

function iconFor(item: NotificationItem): string {
  if (item.type === 'USER_OUTBID') return '⚡';
  if (item.type === 'AUCTION_ENDING_SOON') return '⏳';
  return item.title.toLowerCase().includes('won') ? '🏆' : '🔨';
}

function actionLabelFor(item: NotificationItem): string {
  if (item.type === 'AUCTION_CLOSED' && item.title.toLowerCase().includes('won')) {
    return 'Checkout ↗';
  }
  return 'Open Lot ↗';
}

export function NotificationsOverlay({
  open,
  notifications,
  unreadCount,
  toast,
  onCloseDrawer,
  onDismissToast,
  onSelectNotification,
  onMarkAllRead,
}: NotificationsOverlayProps) {
  return (
    <>
      {toast && (
        <div className="notif-toast" role="status" aria-live="polite">
          <div className="notif-toast-icon" aria-hidden="true">
            {iconFor(toast)}
          </div>
          <div className="notif-toast-body">
            <div className="notif-toast-title">{toast.title}</div>
            <div className="notif-toast-msg">{toast.message}</div>
          </div>
          <div className="notif-toast-actions">
            <button
              type="button"
              className="notif-toast-cta"
              onClick={() => {
                onDismissToast();
                onSelectNotification(toast);
              }}
            >
              {actionLabelFor(toast)}
            </button>
            <button
              type="button"
              className="notif-close-btn"
              onClick={onDismissToast}
              aria-label="Dismiss alert"
            >
              ×
            </button>
          </div>
        </div>
      )}

      {open && (
        <div
          className="notif-backdrop"
          role="dialog"
          aria-modal="true"
          aria-label="Notifications"
          onClick={onCloseDrawer}
        >
          <aside className="notif-drawer" onClick={(e) => e.stopPropagation()}>
            <header className="notif-drawer-header">
              <div>
                <h2 className="notif-drawer-title">Notifications</h2>
                <span className="notif-drawer-sub">
                  {unreadCount > 0 ? `${unreadCount} unread` : 'All caught up'}
                </span>
              </div>
              <div className="notif-drawer-actions">
                {unreadCount > 0 && (
                  <button type="button" className="notif-mark-all-btn" onClick={onMarkAllRead}>
                    Mark all read
                  </button>
                )}
                <button
                  type="button"
                  className="notif-close-btn"
                  onClick={onCloseDrawer}
                  aria-label="Close notifications"
                >
                  ×
                </button>
              </div>
            </header>

            {notifications.length === 0 ? (
              <div className="notif-empty">
                <p>No alerts yet.</p>
                <span>Outbid, ending-soon, and winning alerts appear here in real time.</span>
              </div>
            ) : (
              <ul className="notif-list">
                {notifications.map((item) => {
                  const isUnread = !item.broadcast && !item.read;
                  return (
                    <li key={item.id}>
                      <button
                        type="button"
                        className={`notif-row ${isUnread ? 'notif-row--unread' : ''}`}
                        onClick={() => onSelectNotification(item)}
                      >
                        <span className="notif-row-icon" aria-hidden="true">
                          {iconFor(item)}
                        </span>
                        <span className="notif-row-content">
                          <span className="notif-row-top">
                            <span className="notif-row-title">{item.title}</span>
                            <span className="notif-row-time">{formatLocalTime(item.createdAtUtc)}</span>
                          </span>
                          <span className="notif-row-msg">{item.message}</span>
                        </span>
                        {isUnread && <span className="notif-unread-dot" aria-label="Unread" />}
                      </button>
                    </li>
                  );
                })}
              </ul>
            )}
          </aside>
        </div>
      )}
    </>
  );
}
