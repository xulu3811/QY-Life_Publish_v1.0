import axios from 'axios';

export const ADMIN_TOKEN_KEY = 'admin_token';
export const ADMIN_PROFILE_KEY = 'admin_profile';

export interface AdminProfile {
  id: string;
  username: string;
  role: string;
  totpEnabled?: boolean;
}

const api = axios.create({
  baseURL: import.meta.env.VITE_API_BASE_URL || '/api',
  timeout: 15000,
});

api.interceptors.request.use(
  (config) => {
    const token = localStorage.getItem(ADMIN_TOKEN_KEY);
    if (token) {
      config.headers.Authorization = `Bearer ${token}`;
    }
    return config;
  },
  (error) => Promise.reject(error),
);

api.interceptors.response.use(
  (response) => response,
  (error) => {
    const status = error.response?.status;
    const msg = String(error.response?.data?.message || '');
    const isSessionInvalid =
      status === 401 ||
      (status === 403 && (msg.includes('不存在') || msg.includes('停用') || msg.includes('失效')));

    if (isSessionInvalid) {
      localStorage.removeItem(ADMIN_TOKEN_KEY);
      localStorage.removeItem(ADMIN_PROFILE_KEY);
      if (!window.location.pathname.endsWith('/login')) {
        window.location.href = '/admin-web/login';
      }
    }
    return Promise.reject(error);
  },
);

export function getStoredAdminProfile(): AdminProfile | null {
  try {
    const raw = localStorage.getItem(ADMIN_PROFILE_KEY);
    return raw ? (JSON.parse(raw) as AdminProfile) : null;
  } catch {
    return null;
  }
}

export async function fetchAdminWsUrl(): Promise<string | null> {
  const token = localStorage.getItem(ADMIN_TOKEN_KEY);
  if (!token) return null;
  const proto = window.location.protocol === 'https:' ? 'wss:' : 'ws:';
  try {
    const res = await api.post('/admin/ws-ticket');
    const ticket = res.data?.data?.ticket;
    if (typeof ticket === 'string' && ticket.length > 0) {
      return `${proto}//${window.location.host}/ws?adminTicket=${encodeURIComponent(ticket)}`;
    }
  } catch {
    /* fall back only if server not yet upgraded */
  }
  return `${proto}//${window.location.host}/ws?adminToken=${encodeURIComponent(token)}`;
}

export default api;
