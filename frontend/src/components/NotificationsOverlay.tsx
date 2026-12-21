import { NotificationItem } from '../api';
import { formatLocalTime, formatMoney } from '../time';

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

function compactToastText(item: NotificationItem): string {
  const price = item.amount != null ? ` · ${formatMoney(item.amount)}` : '';
  if (item.type === 'USER_OUTBID') return `Outbid${price}`;
  if (item.type === 'AUCTION_ENDING_SOON') return `Ending soon${price}`;
  if (item.title.toLowerCase().includes('won')) return `Auction won${price}`;
  return `Auction closed`;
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
        <div
          key={toast.id}
          className={`notif-toast notif-toast--${toast.type.toLowerCase()}`}
          role="status"
          aria-live="polite"
        >
          <button
            type="button"
            className="notif-toast-trigger"
            onClick={() => {
              onDismissToast();
              onSelectNotification(toast);
            }}
          >
            <span className="notif-toast-dot" aria-hidden="true">
              {iconFor(toast)}
            </span>
            <span className="notif-toast-text">{compactToastText(toast)}</span>
          </button>
          <button
            type="button"
            className="notif-toast-dismiss"
            onClick={onDismissToast}
            aria-label="Dismiss alert"
          >
            ×
          </button>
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
