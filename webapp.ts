export interface TelegramUserUnsafe {
  id: number;
  first_name?: string;
  last_name?: string;
  username?: string;
  language_code?: string;
  is_premium?: boolean;
  photo_url?: string;
}

interface TelegramWebAppInstance {
  initData?: string;
  initDataUnsafe?: {
    user?: TelegramUserUnsafe;
    start_param?: string;
  };
  version?: string;
  platform?: string;
  colorScheme?: 'light' | 'dark';
  isExpanded?: boolean;
  viewportHeight?: number;
  viewportStableHeight?: number;
  safeAreaInset?: { top?: number; bottom?: number; left?: number; right?: number };
  contentSafeAreaInset?: { top?: number; bottom?: number; left?: number; right?: number };
  BackButton?: {
    isVisible: boolean;
    show: () => void;
    hide: () => void;
    onClick: (cb: () => void) => void;
    offClick: (cb: () => void) => void;
  };
  HapticFeedback?: {
    impactOccurred: (style: 'light' | 'medium' | 'heavy' | 'rigid' | 'soft') => void;
    notificationOccurred: (type: 'error' | 'success' | 'warning') => void;
    selectionChanged: () => void;
  };
  ready: () => void;
  expand: () => void;
  disableVerticalSwipes?: () => void;
  setHeaderColor?: (color: string) => void;
  setBackgroundColor?: (color: string) => void;
  openLink?: (url: string, options?: { try_instant_view?: boolean }) => void;
  openTelegramLink?: (url: string) => void;
  showConfirm?: (message: string, cb: (ok: boolean) => void) => void;
  showAlert?: (message: string, cb?: () => void) => void;
  onEvent?: (eventType: string, cb: () => void) => void;
  offEvent?: (eventType: string, cb: () => void) => void;
}

declare global {
  interface Window {
    Telegram?: {
      WebApp?: TelegramWebAppInstance;
    };
  }
}

export function getTelegramWebApp(): TelegramWebAppInstance | null {
  if (typeof window === 'undefined') return null;
  return window.Telegram?.WebApp || null;
}

export function isInsideTelegram(): boolean {
  const tg = getTelegramWebApp();
  return Boolean(tg && tg.initData && tg.initData.length > 0);
}

export function getTelegramInitData(): string {
  return getTelegramWebApp()?.initData || '';
}

export function getTelegramUnsafeUser(): TelegramUserUnsafe | null {
  return getTelegramWebApp()?.initDataUnsafe?.user || null;
}

function syncViewportCssVars(tg: TelegramWebAppInstance | null): void {
  if (typeof document === 'undefined') return;
  const root = document.documentElement;
  const topInset =
    (tg?.safeAreaInset?.top || 0) + (tg?.contentSafeAreaInset?.top || 0);
  const bottomInset =
    (tg?.safeAreaInset?.bottom || 0) + (tg?.contentSafeAreaInset?.bottom || 0);

  root.style.setProperty('--tg-safe-top', `${Math.max(0, topInset)}px`);
  root.style.setProperty('--tg-safe-bottom', `${Math.max(0, bottomInset)}px`);
  if (tg?.viewportStableHeight) {
    root.style.setProperty('--tg-viewport-height', `${tg.viewportStableHeight}px`);
  }
}

export function initTelegramWebApp(): void {
  const tg = getTelegramWebApp();
  if (!tg) return;
  try {
    tg.ready();
    tg.expand();
    tg.disableVerticalSwipes?.();
    syncViewportCssVars(tg);
    tg.onEvent?.('viewportChanged', () => syncViewportCssVars(tg));
    tg.onEvent?.('safeAreaChanged', () => syncViewportCssVars(tg));
    tg.onEvent?.('contentSafeAreaChanged', () => syncViewportCssVars(tg));
  } catch {
    // Ignore outside Telegram host
  }
}

export function syncTelegramChromeColors(
  bgHex: string,
  headerHex?: string
): void {
  const tg = getTelegramWebApp();
  if (!tg) return;
  try {
    tg.setBackgroundColor?.(bgHex);
    tg.setHeaderColor?.(headerHex || bgHex);
  } catch {
    // Supported in Bot API 6.1+
  }
}

export function triggerHaptic(
  kind: 'light' | 'medium' | 'heavy' | 'success' | 'warning' | 'error' | 'selection'
): void {
  const hf = getTelegramWebApp()?.HapticFeedback;
  if (!hf) return;
  try {
    if (kind === 'selection') {
      hf.selectionChanged();
    } else if (kind === 'success' || kind === 'warning' || kind === 'error') {
      hf.notificationOccurred(kind);
    } else {
      hf.impactOccurred(kind);
    }
  } catch {
    // Ignore
  }
}

export function bindTelegramBackButton(
  visible: boolean,
  handler: () => void
): () => void {
  const bb = getTelegramWebApp()?.BackButton;
  if (!bb) return () => {};
  try {
    if (visible) {
      bb.onClick(handler);
      bb.show();
    } else {
      bb.hide();
    }
    return () => {
      try {
        bb.offClick(handler);
      } catch {
        // Ignore
      }
    };
  } catch {
    return () => {};
  }
}

export function openExternalUrl(url: string): void {
  const clean = (url || '').trim();
  if (!clean) return;
  const tg = getTelegramWebApp();
  if (tg) {
    if (clean.startsWith('https://t.me/') || clean.startsWith('tg://')) {
      if (tg.openTelegramLink) {
        tg.openTelegramLink(clean);
        return;
      }
    } else if (tg.openLink) {
      tg.openLink(clean);
      return;
    }
  }
  if (typeof window !== 'undefined') {
    window.open(clean, '_blank', 'noopener,noreferrer');
  }
}
