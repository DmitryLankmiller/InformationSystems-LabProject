import type { AuthSession } from './api';

const storageKey = `cityspace.session:${import.meta.env.BASE_URL}`;

export function expiresAt(accessToken: string): number {
	try {
		const [, payload] = accessToken.split('.');
		if (!payload) return 0;
		const { exp } = JSON.parse(atob(payload.replace(/-/g, '+').replace(/_/g, '/')));
		return typeof exp === 'number' && Number.isSafeInteger(exp) ? exp * 1000 : 0;
	} catch {
		return 0;
	}
}

export function restoreSession(): AuthSession | null {
	try {
		const stored = localStorage.getItem(storageKey);
		if (!stored) return null;
		const session: Partial<AuthSession> | null = JSON.parse(stored);
		if (
			typeof session?.accessToken === 'string' &&
			typeof session.user?.id === 'number' &&
			typeof session.user.login === 'string' &&
			(session.user.role === 'USER' || session.user.role === 'ADMIN') &&
			expiresAt(session.accessToken) > Date.now()
		) {
			return { accessToken: session.accessToken, user: session.user };
		}
	} catch {
		// Storage may be unavailable or contain an invalid entry.
	}
	return null;
}

export function storeSession(session: AuthSession | null) {
	try {
		if (session) localStorage.setItem(storageKey, JSON.stringify(session));
		else localStorage.removeItem(storageKey);
	} catch {
		// The current tab can still use the in-memory session.
	}
}
