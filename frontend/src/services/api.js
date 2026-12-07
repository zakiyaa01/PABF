import axios from 'axios';

const API_BASE_URL = 'http://localhost:8080/api';

const api = axios.create({
  baseURL: API_BASE_URL,
  headers: {
    'Content-Type': 'application/json',
  },
});

// Auto-attach JWT Bearer token
api.interceptors.request.use((config) => {
  const savedUser = localStorage.getItem('asrama_user');
  if (savedUser) {
    try {
      const parsed = JSON.parse(savedUser);
      if (parsed.token) {
        config.headers.Authorization = `Bearer ${parsed.token}`;
      }
    } catch (e) {
      console.error('Error parsing token', e);
    }
  }
  return config;
});

// Auto-logout on 401 Unauthorized / Token Expired
api.interceptors.response.use(
  (response) => response,
  (error) => {
    if (error.response && error.response.status === 401) {
      localStorage.removeItem('asrama_user');
      window.location.href = '/login';
    }
    return Promise.reject(error);
  }
);

export const authService = {
  login: async (identifier, password, deviceId = null, isBiometric = false) => {
    const response = await api.post('/auth/login', {
      identifier,
      password,
      deviceId,
      isBiometric,
    });
    return response.data;
  },
  refreshToken: async (refreshToken) => {
    const response = await api.post('/auth/refresh', { refreshToken });
    return response.data;
  },
  logout: async () => {
    try {
      const saved = localStorage.getItem('asrama_user');
      const parsed = saved ? JSON.parse(saved) : null;
      await api.post('/auth/logout', {
        refreshToken: parsed?.refreshToken || null,
      });
    } catch {
      // Tetap lanjutkan pembersihan sesi lokal meski request logout gagal
    } finally {
      localStorage.removeItem('asrama_user');
    }
  },
  getMe: async () => {
    const response = await api.get('/auth/me');
    return response.data;
  },
  updateProfile: async (payload) => {
    const response = await api.put('/auth/profile', payload);
    return response.data;
  },
  changePassword: async (oldPassword, newPassword) => {
    const response = await api.post('/auth/change-password', { oldPassword, newPassword });
    return response.data;
  },
  forgotPassword: async (email) => {
    const response = await api.post('/auth/forgot-password', { email });
    return response.data;
  },
  resetPassword: async (token, newPassword) => {
    const response = await api.post('/auth/reset-password', { token, newPassword });
    return response.data;
  },
  getMyAlokasi: async () => {
    const response = await api.get('/auth/my-alokasi');
    return response.data;
  },
};

export const presensiService = {
  submitPresensi: async (payload) => {
    const response = await api.post('/presensi', payload);
    return response.data;
  },
  validateLocation: async (coords) => {
    const response = await api.post('/presensi/validate-location', coords);
    return response.data;
  },
  getStatusHariIni: async (userId) => {
    const response = await api.get(`/presensi/status-hari-ini/${userId}`);
    return response.data;
  },
  getUserPresensi: async (userId) => {
    const response = await api.get(`/presensi/user/${userId}`);
    return response.data;
  },
  getPresensiFasilBinaan: async (fasilId, tanggal = null) => {
    const url = tanggal ? `/presensi/fasil/binaan/${fasilId}?tanggal=${tanggal}` : `/presensi/fasil/binaan/${fasilId}`;
    const response = await api.get(url);
    return response.data;
  },
  getAllPresensi: async (tanggal = null) => {
    const url = tanggal ? `/presensi?tanggal=${tanggal}` : '/presensi';
    const response = await api.get(url);
    return response.data;
  },
  koreksiPresensi: async (id, statusBaru, alasan) => {
    const response = await api.patch(`/presensi/${id}/koreksi`, { statusBaru, alasan });
    return response.data;
  },
  getAuditLogs: async (presensiId) => {
    const response = await api.get(`/presensi/${presensiId}/audit-logs`);
    return response.data;
  },
  getAllAuditLogs: async () => {
    const response = await api.get('/presensi/audit-logs');
    return response.data;
  },
  exportPresensiExcelUrl: (start, end) => {
    let url = `${API_BASE_URL}/presensi/export/excel`;
    const params = [];
    if (start) params.push(`start=${start}`);
    if (end) params.push(`end=${end}`);
    return params.length > 0 ? `${url}?${params.join('&')}` : url;
  },
  downloadPresensiExcel: async (start, end) => {
    const params = [];
    if (start) params.push(`start=${start}`);
    if (end) params.push(`end=${end}`);
    const url = params.length > 0 ? `/presensi/export/excel?${params.join('&')}` : '/presensi/export/excel';
    const response = await api.get(url, { responseType: 'blob' });
    const blobUrl = window.URL.createObjectURL(new Blob([response.data]));
    const link = document.createElement('a');
    link.href = blobUrl;
    link.setAttribute('download', 'Rekap_Presensi_Asrama_UNAND.xlsx');
    document.body.appendChild(link);
    link.click();
    link.remove();
    window.URL.revokeObjectURL(blobUrl);
  },
};

export const izinService = {
  submitIzin: async (payload) => {
    const response = await api.post('/izin', payload);
    return response.data;
  },
  getUserIzin: async (userId) => {
    const response = await api.get(`/izin/user/${userId}`);
    return response.data;
  },
  getIzinFasil: async (fasilId, status = null) => {
    const url = status ? `/izin/fasil/${fasilId}?status=${status}` : `/izin/fasil/${fasilId}`;
    const response = await api.get(url);
    return response.data;
  },
  getAllIzin: async () => {
    const response = await api.get('/izin');
    return response.data;
  },
  reviewIzin: async (id, status, catatanFasil) => {
    const response = await api.patch(`/izin/${id}/keputusan`, {
      status,
      catatanFasil,
    });
    return response.data;
  },
};

export const adminService = {
  getAllUsers: async (role = null) => {
    const url = role ? `/admin/users?role=${role}` : '/admin/users';
    const response = await api.get(url);
    return response.data;
  },
  createUser: async (userData) => {
    const response = await api.post('/admin/users', userData);
    return response.data;
  },
  updateUser: async (id, userData) => {
    const response = await api.put(`/admin/users/${id}`, userData);
    return response.data;
  },
  toggleActive: async (id) => {
    const response = await api.patch(`/admin/users/${id}/toggle-active`);
    return response.data;
  },
  resetPassword: async (id, newPassword) => {
    const response = await api.post(`/admin/users/${id}/reset-password`, { newPassword });
    return response.data;
  },
  bindDevice: async (id, deviceId) => {
    const response = await api.post(`/admin/users/${id}/bind-device`, { deviceId });
    return response.data;
  },
  unbindDevice: async (id) => {
    const response = await api.post(`/admin/users/${id}/unbind-device`);
    return response.data;
  },
  getAllFasilAlokasi: async () => {
    const response = await api.get('/admin/fasil/alokasi');
    return response.data;
  },
  getFasilAlokasiReconciliation: async () => {
    const response = await api.get('/admin/fasil/alokasi/rekonsiliasi');
    return response.data;
  },
  assignFasilToLorong: async (fasilId, gedungId, lorong, confirmReconcile = false) => {
    const response = await api.post('/admin/fasil/alokasi', {
      fasilId: Number(fasilId),
      gedungId: Number(gedungId),
      lorong,
      confirmReconcile,
    });
    return response.data;
  },
  updateFasilAlokasi: async (id, fasilId, confirmReconcile = false) => {
    const response = await api.put(`/admin/fasil/alokasi/${id}`, {
      fasilId: Number(fasilId),
      confirmReconcile,
    });
    return response.data;
  },
  deleteFasilAlokasi: async (id) => {
    const response = await api.delete(`/admin/fasil/alokasi/${id}`);
    return response.data;
  },
  getAnalytics: async () => {
    const response = await api.get('/admin/analytics');
    return response.data;
  },
  exportPenghuniExcelUrl: () => `${API_BASE_URL}/admin/penghuni/export-excel`,
  downloadPenghuniExcel: async () => {
    const response = await api.get('/admin/penghuni/export-excel', { responseType: 'blob' });
    const blobUrl = window.URL.createObjectURL(new Blob([response.data]));
    const link = document.createElement('a');
    link.href = blobUrl;
    link.setAttribute('download', 'Master_Penghuni_Asrama_UNAND.xlsx');
    document.body.appendChild(link);
    link.click();
    link.remove();
    window.URL.revokeObjectURL(blobUrl);
  },
  importPenghuniExcel: async (file) => {
    const formData = new FormData();
    formData.append('file', file);
    const response = await api.post('/admin/penghuni/import-excel', formData, {
      headers: { 'Content-Type': 'multipart/form-data' },
    });
    return response.data;
  },
  getAllGedung: async () => {
    const response = await api.get('/admin/gedung');
    return response.data;
  },
  createGedung: async (data) => {
    const response = await api.post('/admin/gedung', data);
    return response.data;
  },
  updateGedung: async (id, data) => {
    const response = await api.put(`/admin/gedung/${id}`, data);
    return response.data;
  },
  deleteGedung: async (id) => {
    const response = await api.delete(`/admin/gedung/${id}`);
    return response.data;
  },
  getAllKamar: async () => {
    const response = await api.get('/admin/kamar');
    return response.data;
  },
  createKamar: async (data) => {
    const response = await api.post('/admin/kamar', data);
    return response.data;
  },
  updateKamar: async (id, data) => {
    const response = await api.put(`/admin/kamar/${id}`, data);
    return response.data;
  },
  deleteKamar: async (id) => {
    const response = await api.delete(`/admin/kamar/${id}`);
    return response.data;
  },
};

export const fileService = {
  fetchProtectedFile: async (filePath) => {
    if (!filePath) return null;
    const normalized = filePath.startsWith('http')
      ? filePath
      : `http://localhost:8080${filePath.startsWith('/') ? '' : '/'}${filePath}`;
    const response = await api.get(normalized, { responseType: 'blob' });
    const contentType = response.headers?.['content-type'] || response.data?.type || '';
    const isPdf = contentType.toLowerCase().includes('pdf') || filePath.toLowerCase().endsWith('.pdf');
    const url = window.URL.createObjectURL(response.data);
    return { url, contentType, isPdf };
  },
  fetchProtectedFileUrl: async (filePath) => {
    const result = await fileService.fetchProtectedFile(filePath);
    return result ? result.url : null;
  },
};

export default api;
