import React, { useState, useEffect } from 'react';
import { useNavigate } from 'react-router-dom';
import { useAuth } from '../contexts/AuthContext';
import { adminService } from '../services/api';
import {
  Shield, Building, Users, Plus, Edit2, Key,
  Trash2, Upload, Download, CheckCircle2,
  XCircle, Search, UserCheck, X, BarChart2,
  ArrowRight, AlertTriangle, Smartphone
} from 'lucide-react';

const DashboardAdmin = ({ activeTab = 'dashboard' }) => {
  const { user: currentUser } = useAuth();
  const navigate = useNavigate();
  const [users, setUsers] = useState([]);
  const [analytics, setAnalytics] = useState(null);
  const [gedungList, setGedungList] = useState([]);
  const [kamarList, setKamarList] = useState([]);
  const [alokasiList, setAlokasiList] = useState([]);
  const [reconciliationList, setReconciliationList] = useState([]);
  const [loading, setLoading] = useState(false);
  const [searchTerm, setSearchTerm] = useState('');
  const [roleFilter, setRoleFilter] = useState('');
  const [message, setMessage] = useState('');
  const [errorMessage, setErrorMessage] = useState('');

  // Modals state
  const [showUserModal, setShowUserModal] = useState(false);
  const [editingUser, setEditingUser] = useState(null);
  const [showPasswordModal, setShowPasswordModal] = useState(false);
  const [selectedUserId, setSelectedUserId] = useState(null);
  const [newPassword, setNewPassword] = useState('');
  const [showImportModal, setShowImportModal] = useState(false);
  const [importFile, setImportFile] = useState(null);

  // Confirm Deactivate User Modal & Device Binding Modals
  const [confirmToggleUser, setConfirmToggleUser] = useState(null);
  const [bindDeviceUser, setBindDeviceUser] = useState(null);
  const [bindDeviceInput, setBindDeviceInput] = useState('');
  const [confirmUnbindUser, setConfirmUnbindUser] = useState(null);

  // Gedung & Kamar CRUD Modals
  const [showGedungModal, setShowGedungModal] = useState(false);
  const [editingGedung, setEditingGedung] = useState(null);
  const [gedungForm, setGedungForm] = useState({
    nama: '',
    latitude: '',
    longitude: '',
    radiusMeter: '50',
    wifiBssid: '',
  });

  const [showKamarModal, setShowKamarModal] = useState(false);
  const [editingKamar, setEditingKamar] = useState(null);
  const [kamarForm, setKamarForm] = useState({
    gedungId: '',
    noKamar: '',
    lantai: '1',
    lorong: '',
  });

  // Assign / Edit Fasil Alokasi Modal
  const [showAssignFasilModal, setShowAssignFasilModal] = useState(false);
  const [editingAlokasi, setEditingAlokasi] = useState(null);
  const [selectedFasilId, setSelectedFasilId] = useState('');
  const [selectedGedungId, setSelectedGedungId] = useState('');
  const [assignedLorong, setAssignedLorong] = useState('');
  const [confirmReconcile, setConfirmReconcile] = useState(false);

  // Form user state
  const [userForm, setUserForm] = useState({
    nim: '',
    nama: '',
    asal: '',
    jenisKelamin: 'L',
    email: '',
    password: '',
    role: 'Penghuni',
    kamarId: '',
    fasilId: '',
    lorongBinaan: '',
    deviceId: '',
    isActive: true,
  });

  const loadData = async () => {
    setLoading(true);
    try {
      const [usersRes, analyticsRes, gedungRes, kamarRes, alokasiRes, reconRes] = await Promise.all([
        adminService.getAllUsers(),
        adminService.getAnalytics(),
        adminService.getAllGedung(),
        adminService.getAllKamar(),
        adminService.getAllFasilAlokasi(),
        adminService.getFasilAlokasiReconciliation(),
      ]);
      if (usersRes.success) setUsers(usersRes.data || []);
      if (analyticsRes.success) setAnalytics(analyticsRes.data);
      if (gedungRes.success) setGedungList(gedungRes.data || []);
      if (kamarRes.success) setKamarList(kamarRes.data || []);
      if (alokasiRes.success) setAlokasiList(alokasiRes.data || []);
      if (reconRes.success) setReconciliationList(reconRes.data || []);
    } catch (err) {
      console.error(err);
    } finally {
      setLoading(false);
    }
  };

  useEffect(() => {
    loadData();
  }, []);

  const handleOpenAddUser = () => {
    setEditingUser(null);
    setUserForm({
      nim: '',
      nama: '',
      asal: '',
      jenisKelamin: 'L',
      email: '',
      password: import.meta.env.DEV ? 'password123' : '',
      role: 'Penghuni',
      kamarId: kamarList[0]?.id || '',
      fasilId: '',
      lorongBinaan: '',
      deviceId: '',
      isActive: true,
    });
    setShowUserModal(true);
  };

  const handleOpenEditUser = (u) => {
    setEditingUser(u);
    setUserForm({
      nim: u.nim || '',
      nama: u.nama || '',
      asal: u.asal || '',
      jenisKelamin: u.jenisKelamin || 'L',
      email: u.email || '',
      password: '',
      role: u.role || 'Penghuni',
      kamarId: u.kamar?.id || '',
      fasilId: u.fasil?.id || '',
      lorongBinaan: u.lorongBinaan || '',
      deviceId: u.deviceId || '',
      isActive: u.isActive !== false,
    });
    setShowUserModal(true);
  };

  const handleSaveUser = async (e) => {
    e.preventDefault();
    try {
      if (editingUser) {
        await adminService.updateUser(editingUser.id, userForm);
        setMessage(`Data pengguna ${userForm.nama} berhasil diperbarui!`);
      } else {
        await adminService.createUser(userForm);
        setMessage(`Pengguna baru ${userForm.nama} berhasil ditambahkan!`);
      }
      setShowUserModal(false);
      loadData();
    } catch (err) {
      alert(err.response?.data?.message || 'Gagal menyimpan pengguna');
    }
  };

  const handleRequestToggleActive = (u) => {
    setErrorMessage('');
    if (u.id === currentUser?.id && u.isActive !== false) {
      setErrorMessage('Administrator tidak diperbolehkan menonaktifkan akunnya sendiri.');
      return;
    }
    if (u.isActive !== false) {
      setConfirmToggleUser(u);
    } else {
      executeToggleActive(u);
    }
  };

  const executeToggleActive = async (targetUser) => {
    if (!targetUser) return;
    setErrorMessage('');
    setMessage('');
    try {
      const res = await adminService.toggleActive(targetUser.id);
      if (res.success) {
        const nextLabel = targetUser.isActive !== false ? 'dinonaktifkan' : 'diaktifkan';
        setMessage(`Akun ${targetUser.nama} (${targetUser.nim || targetUser.email}) berhasil ${nextLabel}!`);
        setConfirmToggleUser(null);
        loadData();
      }
    } catch (err) {
      setErrorMessage(err.response?.data?.message || 'Gagal mengubah status akun');
      setConfirmToggleUser(null);
    }
  };

  const handleResetPassword = async (e) => {
    e.preventDefault();
    try {
      await adminService.resetPassword(selectedUserId, newPassword);
      setMessage('Kata sandi berhasil direset dan seluruh sesi JWT lama pengguna telah dicabut!');
      setShowPasswordModal(false);
      setNewPassword('');
    } catch (err) {
      setErrorMessage(err.response?.data?.message || 'Gagal mereset kata sandi');
    }
  };

  const handleOpenBindDevice = (u) => {
    setBindDeviceUser(u);
    setBindDeviceInput(u.deviceId || '');
  };

  const handleConfirmBindDevice = async (e) => {
    e.preventDefault();
    if (!bindDeviceUser || !bindDeviceInput.trim()) return;
    setErrorMessage('');
    setMessage('');
    try {
      const res = await adminService.bindDevice(bindDeviceUser.id, bindDeviceInput.trim());
      if (res.success) {
        setMessage(`Perangkat ${bindDeviceUser.nama} berhasil diikat (Bind Device: ${bindDeviceInput.trim()})!`);
        setBindDeviceUser(null);
        setBindDeviceInput('');
        loadData();
      }
    } catch (err) {
      setErrorMessage(err.response?.data?.message || 'Gagal mengikat perangkat pengguna');
    }
  };

  const handleConfirmUnbindDevice = async () => {
    if (!confirmUnbindUser) return;
    setErrorMessage('');
    setMessage('');
    try {
      const res = await adminService.unbindDevice(confirmUnbindUser.id);
      if (res.success) {
        setMessage(`Ikatan perangkat ${confirmUnbindUser.nama} berhasil dilepas (Unbind Device)!`);
        setConfirmUnbindUser(null);
        loadData();
      }
    } catch (err) {
      setErrorMessage(err.response?.data?.message || 'Gagal melepas ikatan perangkat');
      setConfirmUnbindUser(null);
    }
  };

  const handleImportExcel = async (e) => {
    e.preventDefault();
    if (!importFile) return;
    try {
      const res = await adminService.importPenghuniExcel(importFile);
      if (res.success) {
        setMessage(res.message);
        setShowImportModal(false);
        setImportFile(null);
        loadData();
      }
    } catch (err) {
      alert(err.response?.data?.message || 'Gagal mengimpor file Excel');
    }
  };

  const handleExportPenghuniExcel = async () => {
    try {
      await adminService.downloadPenghuniExcel();
    } catch (err) {
      alert('Gagal mengekspor data penghuni ke Excel.');
    }
  };

  // --- Gedung CRUD Handlers ---
  const handleOpenAddGedung = () => {
    setEditingGedung(null);
    setGedungForm({ nama: '', latitude: '', longitude: '', radiusMeter: '50', wifiBssid: '' });
    setShowGedungModal(true);
  };

  const handleOpenEditGedung = (g) => {
    setEditingGedung(g);
    setGedungForm({
      nama: g.nama || '',
      latitude: g.latitude != null ? String(g.latitude) : '',
      longitude: g.longitude != null ? String(g.longitude) : '',
      radiusMeter: g.radiusMeter != null ? String(g.radiusMeter) : '50',
      wifiBssid: g.wifiBssid || '',
    });
    setShowGedungModal(true);
  };

  const handleSaveGedung = async (e) => {
    e.preventDefault();
    setErrorMessage('');
    setMessage('');
    const payload = {
      nama: gedungForm.nama.trim(),
      latitude: parseFloat(gedungForm.latitude),
      longitude: parseFloat(gedungForm.longitude),
      radiusMeter: parseFloat(gedungForm.radiusMeter),
      wifiBssid: gedungForm.wifiBssid.trim() || null,
    };
    try {
      if (editingGedung) {
        const res = await adminService.updateGedung(editingGedung.id, payload);
        if (res.success) setMessage(`Gedung "${payload.nama}" berhasil diperbarui!`);
      } else {
        const res = await adminService.createGedung(payload);
        if (res.success) setMessage(`Gedung "${payload.nama}" berhasil ditambahkan!`);
      }
      setShowGedungModal(false);
      loadData();
    } catch (err) {
      setErrorMessage(err.response?.data?.message || 'Gagal menyimpan data gedung');
    }
  };

  const handleDeleteGedung = async (g) => {
    if (!window.confirm(`Apakah Anda yakin ingin menghapus gedung "${g.nama}"?`)) return;
    setErrorMessage('');
    setMessage('');
    try {
      const res = await adminService.deleteGedung(g.id);
      if (res.success) {
        setMessage(`Gedung "${g.nama}" berhasil dihapus!`);
        loadData();
      }
    } catch (err) {
      setErrorMessage(err.response?.data?.message || 'Gagal menghapus gedung');
    }
  };

  // --- Kamar CRUD Handlers ---
  const handleOpenAddKamar = (defaultGedungId = '') => {
    setEditingKamar(null);
    setKamarForm({
      gedungId: defaultGedungId ? String(defaultGedungId) : (gedungList[0]?.id ? String(gedungList[0].id) : ''),
      noKamar: '',
      lantai: '1',
      lorong: '',
    });
    setShowKamarModal(true);
  };

  const handleOpenEditKamar = (k) => {
    setEditingKamar(k);
    setKamarForm({
      gedungId: k.gedung?.id ? String(k.gedung.id) : '',
      noKamar: k.noKamar || '',
      lantai: k.lantai != null ? String(k.lantai) : '1',
      lorong: k.lorong || '',
    });
    setShowKamarModal(true);
  };

  const handleSaveKamar = async (e) => {
    e.preventDefault();
    setErrorMessage('');
    setMessage('');
    const payload = {
      gedungId: Number(kamarForm.gedungId),
      noKamar: kamarForm.noKamar.trim(),
      lantai: Number(kamarForm.lantai),
      lorong: kamarForm.lorong.trim(),
    };
    try {
      if (editingKamar) {
        const res = await adminService.updateKamar(editingKamar.id, payload);
        if (res.success) setMessage(`Kamar "${payload.noKamar}" berhasil diperbarui!`);
      } else {
        const res = await adminService.createKamar(payload);
        if (res.success) setMessage(`Kamar "${payload.noKamar}" berhasil ditambahkan!`);
      }
      setShowKamarModal(false);
      loadData();
    } catch (err) {
      setErrorMessage(err.response?.data?.message || 'Gagal menyimpan data kamar');
    }
  };

  const handleDeleteKamar = async (k) => {
    if (!window.confirm(`Apakah Anda yakin ingin menghapus kamar "${k.noKamar}" (${k.gedung?.nama || ''})?`)) return;
    setErrorMessage('');
    setMessage('');
    try {
      const res = await adminService.deleteKamar(k.id);
      if (res.success) {
        setMessage(`Kamar "${k.noKamar}" berhasil dihapus!`);
        loadData();
      }
    } catch (err) {
      setErrorMessage(err.response?.data?.message || 'Gagal menghapus kamar');
    }
  };

  // --- Alokasi Fasil Multi-Lorong / Multi-Gedung Handlers ---
  const getLorongOptionsForGedung = (gId) => {
    if (!gId) return [];
    const seen = new Set();
    const list = [];
    kamarList
      .filter((k) => String(k.gedung?.id) === String(gId) && k.lorong && k.lorong.trim())
      .forEach((k) => {
        const trimmed = k.lorong.trim();
        const key = trimmed.toLowerCase();
        if (!seen.has(key)) {
          seen.add(key);
          list.push(trimmed);
        }
      });
    return list;
  };

  const handleOpenAddAlokasi = (prefillGedungId = '', prefillLorong = '', prefillFasilId = '') => {
    const gId = prefillGedungId ? String(prefillGedungId) : (gedungList[0]?.id ? String(gedungList[0].id) : '');
    const lorongs = getLorongOptionsForGedung(gId);
    setEditingAlokasi(null);
    setSelectedFasilId(prefillFasilId ? String(prefillFasilId) : '');
    setSelectedGedungId(gId);
    setAssignedLorong(prefillLorong || lorongs[0] || '');
    setConfirmReconcile(false);
    setShowAssignFasilModal(true);
  };

  const handleOpenEditAlokasi = (alokasi) => {
    setEditingAlokasi(alokasi);
    setSelectedFasilId(alokasi.fasil?.id ? String(alokasi.fasil.id) : '');
    setSelectedGedungId(alokasi.gedung?.id ? String(alokasi.gedung.id) : '');
    setAssignedLorong(alokasi.lorong || '');
    setConfirmReconcile(false);
    setShowAssignFasilModal(true);
  };

  const handleSelectedGedungChange = (newGedungId) => {
    setSelectedGedungId(newGedungId);
    const lorongs = getLorongOptionsForGedung(newGedungId);
    setAssignedLorong(lorongs[0] || '');
    setConfirmReconcile(false);
  };

  const currentSelectedRecon = reconciliationList.find(
    (r) => String(r.gedungId) === String(selectedGedungId)
      && r.lorong?.toLowerCase() === (assignedLorong || '').toLowerCase()
  );

  const handleAssignFasil = async (e) => {
    e.preventDefault();
    setErrorMessage('');
    setMessage('');
    try {
      if (editingAlokasi) {
        const res = await adminService.updateFasilAlokasi(editingAlokasi.id, selectedFasilId, confirmReconcile);
        if (res.success) {
          setMessage(res.message || 'Alokasi Fasilitator berhasil diperbarui!');
          setShowAssignFasilModal(false);
          loadData();
        }
      } else {
        const res = await adminService.assignFasilToLorong(selectedFasilId, selectedGedungId, assignedLorong, confirmReconcile);
        if (res.success) {
          setMessage(res.message || `Fasilitator berhasil dialokasikan ke ${assignedLorong}!`);
          setShowAssignFasilModal(false);
          loadData();
        }
      }
    } catch (err) {
      setErrorMessage(err.response?.data?.message || 'Gagal menyimpan alokasi fasilitator');
    }
  };

  const handleDeleteAlokasi = async (alokasi) => {
    if (!window.confirm(`Lepas alokasi ${alokasi.fasil?.nama} dari ${alokasi.gedung?.nama} - ${alokasi.lorong}?`)) return;
    setErrorMessage('');
    setMessage('');
    try {
      const res = await adminService.deleteFasilAlokasi(alokasi.id);
      if (res.success) {
        setMessage('Alokasi Fasilitator berhasil dilepas!');
        loadData();
      }
    } catch (err) {
      setErrorMessage(err.response?.data?.message || 'Gagal melepas alokasi fasilitator');
    }
  };

  const filteredUsers = users.filter((u) => {
    const matchesSearch =
      (u.nama && u.nama.toLowerCase().includes(searchTerm.toLowerCase())) ||
      (u.nim && u.nim.toLowerCase().includes(searchTerm.toLowerCase())) ||
      (u.email && u.email.toLowerCase().includes(searchTerm.toLowerCase()));
    const matchesRole = roleFilter ? u.role === roleFilter : true;
    return matchesSearch && matchesRole;
  });

  const currentTab = (activeTab === 'users' || activeTab === 'gedung') ? activeTab : 'dashboard';

  return (
    <div>
      {/* Admin Header */}
      <div className="card" style={{
        marginBottom: '1.5rem',
        background: 'linear-gradient(135deg, #047857 0%, #065f46 100%)',
        color: '#fff',
        border: 'none',
        borderRadius: '16px'
      }}>
        <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center', flexWrap: 'wrap', gap: '1rem' }}>
          <div>
            <span style={{ background: '#fbbf24', color: '#000', fontSize: '0.75rem', fontWeight: 800, padding: '2px 8px', borderRadius: '4px' }}>
              ADMINISTRATOR ASRAMA PUSAT
            </span>
            <h1 style={{ fontSize: '1.6rem', fontWeight: 800, margin: '0.5rem 0 0.25rem' }}>
              {currentTab === 'users' ? 'Manajemen Pengguna & Device Binding' :
               currentTab === 'gedung' ? 'Pemetaan Gedung, Kamar & Geofence' :
               'SIA-Asrama Master Data & Executive Analytics'}
            </h1>
            <p style={{ fontSize: '0.85rem', color: '#a7f3d0', margin: 0 }}>
              {currentTab === 'users' ? 'Kelola akun penghuni, fasilitator, admin, reset kata sandi, dan reset binding hardware device ID.' :
               currentTab === 'gedung' ? 'Konfigurasi titik koordinat geofencing, radius meter, Wi-Fi BSSID asrama, dan penugasan fasilitator lorong.' :
               'Manajemen Terpadu Gedung, Kamar, Akun Mahasiswa, Fasilitator, dan Laporan Eksekutif Universitas.'}
            </p>
          </div>

          <div style={{ display: 'flex', gap: '0.5rem', flexWrap: 'wrap' }}>
            {currentTab === 'users' && (
              <>
                <button
                  type="button"
                  onClick={handleExportPenghuniExcel}
                  className="btn btn-secondary"
                  style={{ background: '#fff', color: '#065f46', border: 'none', fontWeight: 700, padding: '0.5rem 1rem', fontSize: '0.8rem', display: 'flex', alignItems: 'center', gap: '6px' }}
                >
                  <Download size={16} /> Ekspor Data (.xlsx)
                </button>
                <button
                  onClick={() => setShowImportModal(true)}
                  className="btn btn-secondary"
                  style={{ background: '#f59e0b', color: '#000', border: 'none', fontWeight: 700, padding: '0.5rem 1rem', fontSize: '0.8rem', display: 'flex', alignItems: 'center', gap: '6px' }}
                >
                  <Upload size={16} /> Impor Massal Excel
                </button>
                <button
                  onClick={handleOpenAddUser}
                  className="btn btn-primary"
                  style={{ background: '#0f172a', border: 'none', padding: '0.5rem 1rem', fontSize: '0.8rem', display: 'flex', alignItems: 'center', gap: '6px' }}
                >
                  <Plus size={16} /> Tambah Akun
                </button>
              </>
            )}
            {currentTab === 'gedung' && (
              <>
                <button
                  onClick={handleOpenAddGedung}
                  className="btn btn-primary"
                  style={{ background: '#0f172a', border: 'none', padding: '0.5rem 0.9rem', fontSize: '0.8rem', display: 'flex', alignItems: 'center', gap: '6px' }}
                >
                  <Plus size={16} /> Tambah Gedung
                </button>
                <button
                  onClick={() => handleOpenAddKamar()}
                  className="btn btn-secondary"
                  style={{ background: '#fff', color: '#065f46', border: 'none', fontWeight: 700, padding: '0.5rem 0.9rem', fontSize: '0.8rem', display: 'flex', alignItems: 'center', gap: '6px' }}
                >
                  <Plus size={16} /> Tambah Kamar
                </button>
                <button
                  onClick={() => handleOpenAddAlokasi()}
                  className="btn btn-secondary"
                  style={{ background: '#fbbf24', color: '#0f172a', border: 'none', fontWeight: 700, padding: '0.5rem 0.9rem', fontSize: '0.8rem', display: 'flex', alignItems: 'center', gap: '6px' }}
                >
                  <UserCheck size={16} /> Alokasikan Fasil
                </button>
              </>
            )}
            {currentTab === 'dashboard' && (
              <>
                <button
                  onClick={() => navigate('/users')}
                  className="btn btn-secondary"
                  style={{ background: 'rgba(255,255,255,0.2)', color: '#fff', border: '1px solid rgba(255,255,255,0.3)', padding: '0.5rem 1rem', fontSize: '0.8rem', display: 'flex', alignItems: 'center', gap: '6px' }}
                >
                  <Users size={16} /> Manajemen User
                </button>
                <button
                  onClick={() => navigate('/gedung')}
                  className="btn btn-secondary"
                  style={{ background: '#fbbf24', color: '#0f172a', border: 'none', fontWeight: 700, padding: '0.5rem 1rem', fontSize: '0.8rem', display: 'flex', alignItems: 'center', gap: '6px' }}
                >
                  <Building size={16} /> Struktur Gedung
                </button>
              </>
            )}
          </div>
        </div>
      </div>

      {message && (
        <div style={{ backgroundColor: '#ecfdf5', color: '#065f46', padding: '0.85rem 1.25rem', borderRadius: '8px', marginBottom: '1rem', border: '1px solid #a7f3d0', display: 'flex', justifyContent: 'space-between', alignItems: 'center' }}>
          <span>✓ {message}</span>
          <button onClick={() => setMessage('')} style={{ background: 'transparent', border: 'none', color: '#065f46', cursor: 'pointer' }}><X size={16} /></button>
        </div>
      )}

      {errorMessage && (
        <div style={{ backgroundColor: '#fef2f2', color: '#991b1b', padding: '0.85rem 1.25rem', borderRadius: '8px', marginBottom: '1rem', border: '1px solid #fecaca', display: 'flex', justifyContent: 'space-between', alignItems: 'center' }}>
          <span>⚠️ {errorMessage}</span>
          <button onClick={() => setErrorMessage('')} style={{ background: 'transparent', border: 'none', color: '#991b1b', cursor: 'pointer' }}><X size={16} /></button>
        </div>
      )}

      {/* ============================================================== */}
      {/* 1. EXECUTIVE DASHBOARD OVERVIEW (currentTab === 'dashboard')    */}
      {/* ============================================================== */}
      {currentTab === 'dashboard' && (
        <>
          {/* System-Wide Analytics Widgets */}
          <div className="grid-3" style={{ marginBottom: '1.5rem' }}>
            <div className="card" style={{ display: 'flex', alignItems: 'center', gap: '1rem', borderLeft: '4px solid #2563eb' }}>
              <div style={{ backgroundColor: '#eff6ff', padding: '0.85rem', borderRadius: '12px' }}>
                <Users size={28} color="#2563eb" />
              </div>
              <div>
                <div style={{ fontSize: '0.75rem', color: '#64748b', fontWeight: 600 }}>Total Penghuni Terdaftar</div>
                <div style={{ fontSize: '1.5rem', fontWeight: 800 }}>{analytics?.totalPenghuni || users.filter((u) => u.role === 'Penghuni').length}</div>
                <div style={{ fontSize: '0.75rem', color: '#2563eb' }}>{users.filter((u) => u.role === 'Fasil').length} Fasilitator Pembina</div>
              </div>
            </div>

            <div className="card" style={{ display: 'flex', alignItems: 'center', gap: '1rem', borderLeft: '4px solid #059669' }}>
              <div style={{ backgroundColor: '#ecfdf5', padding: '0.85rem', borderRadius: '12px' }}>
                <BarChart2 size={28} color="#059669" />
              </div>
              <div>
                <div style={{ fontSize: '0.75rem', color: '#64748b', fontWeight: 600 }}>Persentase Kehadiran Hari Ini</div>
                <div style={{ fontSize: '1.5rem', fontWeight: 800, color: '#059669' }}>
                  {analytics?.attendancePercentageToday || 85}%
                </div>
                <div style={{ fontSize: '0.75rem', color: '#64748b' }}>Hadir: {analytics?.hadirToday || 2} | Izin: {analytics?.izinToday || 1}</div>
              </div>
            </div>

            <div className="card" style={{ display: 'flex', alignItems: 'center', gap: '1rem', borderLeft: '4px solid #d97706' }}>
              <div style={{ backgroundColor: '#fef3c7', padding: '0.85rem', borderRadius: '12px' }}>
                <Building size={28} color="#d97706" />
              </div>
              <div>
                <div style={{ fontSize: '0.75rem', color: '#64748b', fontWeight: 600 }}>Kapasitas Asrama UNAND</div>
                <div style={{ fontSize: '1.5rem', fontWeight: 800 }}>{gedungList.length || 2} Gedung</div>
                <div style={{ fontSize: '0.75rem', color: '#d97706' }}>{kamarList.length || 2} Kamar Aktif Terpetakan</div>
              </div>
            </div>
          </div>

          {/* Quick Access Shortcut Cards */}
          <div className="grid-2" style={{ marginBottom: '1.5rem' }}>
            <div className="card" style={{ borderRadius: '16px' }}>
              <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center', marginBottom: '0.75rem' }}>
                <div style={{ display: 'flex', alignItems: 'center', gap: '0.5rem' }}>
                  <Users size={20} color="#2563eb" />
                  <strong>Master Data Pengguna & Device Binding</strong>
                </div>
                <span className="badge-role" style={{ background: '#eff6ff', color: '#1d4ed8', fontWeight: 700 }}>
                  {users.length} Akun
                </span>
              </div>
              <p style={{ fontSize: '0.8rem', color: '#64748b', margin: '0 0 1rem 0' }}>
                Manajemen akun Santri & Fasil, reset password, enkripsi credential, dan reset device hardware UUID.
              </p>
              <button
                onClick={() => navigate('/users')}
                className="btn btn-secondary"
                style={{ width: '100%', padding: '0.6rem', fontSize: '0.85rem', display: 'flex', alignItems: 'center', justifyContent: 'center', gap: '0.5rem' }}
              >
                <span>Buka Manajemen Pengguna</span> <ArrowRight size={14} />
              </button>
            </div>

            <div className="card" style={{ borderRadius: '16px' }}>
              <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center', marginBottom: '0.75rem' }}>
                <div style={{ display: 'flex', alignItems: 'center', gap: '0.5rem' }}>
                  <Building size={20} color="#059669" />
                  <strong>Pemetaan Gedung, Kamar & Geofencing</strong>
                </div>
                <span className="badge-role" style={{ background: '#ecfdf5', color: '#047857', fontWeight: 700 }}>
                  {gedungList.length} Gedung
                </span>
              </div>
              <p style={{ fontSize: '0.8rem', color: '#64748b', margin: '0 0 1rem 0' }}>
                Pengaturan koordinat GPS Haversine, radius meter, Wi-Fi BSSID validasi, serta penugasan fasil ke lorong.
              </p>
              <button
                onClick={() => navigate('/gedung')}
                className="btn btn-secondary"
                style={{ width: '100%', padding: '0.6rem', fontSize: '0.85rem', display: 'flex', alignItems: 'center', justifyContent: 'center', gap: '0.5rem' }}
              >
                <span>Kelola Struktur Asrama</span> <ArrowRight size={14} />
              </button>
            </div>
          </div>

          {/* System Security & Architecture Overview */}
          <div className="card" style={{ marginBottom: '1.5rem', background: '#f8fafc', border: '1px solid #e2e8f0' }}>
            <h4 style={{ margin: '0 0 0.75rem 0', fontSize: '0.9rem', color: '#0f172a', display: 'flex', alignItems: 'center', gap: '0.5rem' }}>
              <Shield size={16} color="#047857" /> Arsitektur Keamanan Enterprise & Status Proteksi
            </h4>
            <div style={{ display: 'grid', gridTemplateColumns: 'repeat(auto-fit, minmax(220px, 1fr))', gap: '0.75rem', fontSize: '0.8rem' }}>
              <div style={{ background: '#fff', padding: '0.75rem', borderRadius: '8px', border: '1px solid #cbd5e1' }}>
                <div style={{ fontWeight: 600, color: '#334155', marginBottom: '2px' }}>🔒 Single-Device Lock</div>
                <div style={{ color: '#059669', fontSize: '0.75rem' }}>Aktif (Device ID Terikat)</div>
              </div>
              <div style={{ background: '#fff', padding: '0.75rem', borderRadius: '8px', border: '1px solid #cbd5e1' }}>
                <div style={{ fontWeight: 600, color: '#334155', marginBottom: '2px' }}>📍 Geofence Enforcement</div>
                <div style={{ color: '#059669', fontSize: '0.75rem' }}>Radius Validasi Haversine</div>
              </div>
              <div style={{ background: '#fff', padding: '0.75rem', borderRadius: '8px', border: '1px solid #cbd5e1' }}>
                <div style={{ fontWeight: 600, color: '#334155', marginBottom: '2px' }}>📸 Anti Fake & Mock GPS</div>
                <div style={{ color: '#059669', fontSize: '0.75rem' }}>Live Geotag Watermark</div>
              </div>
              <div style={{ background: '#fff', padding: '0.75rem', borderRadius: '8px', border: '1px solid #cbd5e1' }}>
                <div style={{ fontWeight: 600, color: '#334155', marginBottom: '2px' }}>🛡️ RBAC & Spring Security</div>
                <div style={{ color: '#059669', fontSize: '0.75rem' }}>JWT Bearer Protection</div>
              </div>
            </div>
          </div>
        </>
      )}

      {/* ============================================================== */}
      {/* 2. GEDUNG & KAMAR TAB (currentTab === 'gedung')                 */}
      {/* ============================================================== */}
      {currentTab === 'gedung' && (
        <>
          <div className="card" style={{ marginBottom: '1.5rem' }}>
            <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center', marginBottom: '1rem', flexWrap: 'wrap', gap: '0.5rem' }}>
              <h3 style={{ fontSize: '1.1rem', fontWeight: 700, margin: 0, display: 'flex', alignItems: 'center', gap: '0.5rem' }}>
                <Building size={18} color="#059669" /> Master Data Gedung &amp; Kamar (Gedung ➔ Lantai ➔ Lorong ➔ Kamar)
              </h3>
              <div style={{ display: 'flex', gap: '0.5rem', flexWrap: 'wrap' }}>
                <button
                  onClick={handleOpenAddGedung}
                  className="btn btn-primary"
                  style={{ padding: '0.4rem 0.8rem', fontSize: '0.75rem', display: 'flex', alignItems: 'center', gap: '4px', background: '#047857' }}
                >
                  <Plus size={14} /> Tambah Gedung
                </button>
                <button
                  onClick={() => handleOpenAddKamar()}
                  className="btn btn-secondary"
                  style={{ padding: '0.4rem 0.8rem', fontSize: '0.75rem', display: 'flex', alignItems: 'center', gap: '4px' }}
                >
                  <Plus size={14} /> Tambah Kamar
                </button>
              </div>
            </div>

            <div className="grid-2">
              {gedungList.map((g) => {
                const kamarsInGedung = kamarList.filter((k) => k.gedung?.id === g.id);
                return (
                  <div key={g.id} style={{ border: '1px solid #e2e8f0', borderRadius: '12px', padding: '1rem', background: '#f8fafc' }}>
                    <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'flex-start', gap: '0.5rem', marginBottom: '0.5rem' }}>
                      <div>
                        <strong style={{ fontSize: '0.95rem', color: '#0f172a' }}>{g.nama}</strong>
                        <div style={{ fontSize: '0.75rem', color: '#64748b', marginTop: '2px' }}>
                          📍 {g.latitude ?? '-'}, {g.longitude ?? '-'} • Radius {g.radiusMeter ?? 50}m
                          {g.wifiBssid ? <> • BSSID: <code style={{ color: '#2563eb' }}>{g.wifiBssid}</code></> : null}
                        </div>
                      </div>
                      <div style={{ display: 'flex', gap: '0.3rem' }}>
                        <button
                          onClick={() => handleOpenEditGedung(g)}
                          className="btn btn-secondary"
                          style={{ padding: '0.25rem 0.5rem', fontSize: '0.72rem' }}
                          title="Edit Gedung"
                        >
                          <Edit2 size={12} /> Edit
                        </button>
                        <button
                          onClick={() => handleDeleteGedung(g)}
                          className="btn btn-secondary"
                          style={{ padding: '0.25rem 0.5rem', fontSize: '0.72rem', color: '#b91c1c', borderColor: '#fecaca', background: '#fef2f2' }}
                          title="Hapus Gedung"
                        >
                          <Trash2 size={12} />
                        </button>
                      </div>
                    </div>

                    <div style={{ fontSize: '0.8rem', color: '#334155', marginTop: '0.75rem' }}>
                      <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center', marginBottom: '0.4rem' }}>
                        <strong>Kamar Terdaftar ({kamarsInGedung.length}):</strong>
                        <button
                          onClick={() => handleOpenAddKamar(g.id)}
                          className="btn btn-secondary"
                          style={{ padding: '0.15rem 0.5rem', fontSize: '0.7rem' }}
                        >
                          + Kamar
                        </button>
                      </div>
                      {kamarsInGedung.length === 0 ? (
                        <span style={{ fontSize: '0.75rem', color: '#94a3b8' }}>Belum ada kamar terdaftar.</span>
                      ) : (
                        <div style={{ display: 'flex', flexDirection: 'column', gap: '0.4rem' }}>
                          {kamarsInGedung.map((k) => (
                            <div key={k.id} style={{ background: '#fff', border: '1px solid #cbd5e1', padding: '0.4rem 0.65rem', borderRadius: '8px', fontSize: '0.76rem', display: 'flex', justifyContent: 'space-between', alignItems: 'center', gap: '0.5rem' }}>
                              <span>
                                <strong>{k.noKamar}</strong> • {k.lorong || '-'} • Lantai {k.lantai}
                              </span>
                              <div style={{ display: 'flex', gap: '0.25rem' }}>
                                <button
                                  onClick={() => handleOpenEditKamar(k)}
                                  className="btn btn-secondary"
                                  style={{ padding: '0.15rem 0.4rem', fontSize: '0.68rem' }}
                                  title="Edit Kamar"
                                >
                                  <Edit2 size={11} />
                                </button>
                                <button
                                  onClick={() => handleDeleteKamar(k)}
                                  className="btn btn-secondary"
                                  style={{ padding: '0.15rem 0.4rem', fontSize: '0.68rem', color: '#b91c1c', borderColor: '#fecaca', background: '#fef2f2' }}
                                  title="Hapus Kamar"
                                >
                                  <Trash2 size={11} />
                                </button>
                              </div>
                            </div>
                          ))}
                        </div>
                      )}
                    </div>
                  </div>
                );
              })}
            </div>
          </div>

          {/* --- PANEL REKONSILIASI & KONFLIK ALOKASI LAMA --- */}
          {reconciliationList.some((r) => r.status !== 'TERKONFIRMASI') && (
            <div className="card" style={{ marginBottom: '1.5rem', border: '1px solid #fde68a', background: '#fffbeb' }}>
              <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center', marginBottom: '0.75rem', flexWrap: 'wrap', gap: '0.5rem' }}>
                <h3 style={{ fontSize: '1rem', fontWeight: 700, margin: 0, color: '#92400e', display: 'flex', alignItems: 'center', gap: '0.5rem' }}>
                  <AlertTriangle size={18} color="#d97706" /> Daftar Alokasi Lama yang Perlu Dikonfirmasi Admin (Rekonsiliasi)
                </h3>
                <span className="badge-role" style={{ background: '#fef3c7', color: '#92400e', fontWeight: 700 }}>
                  {reconciliationList.filter((r) => r.status !== 'TERKONFIRMASI').length} Lokasi Menunggu Konfirmasi
                </span>
              </div>
              <p style={{ fontSize: '0.8rem', color: '#78350f', marginTop: 0, marginBottom: '0.85rem' }}>
                Tabel <code>fasil_alokasi</code> dibuat tanpa backfill otomatis agar data penugasan lama tidak tertimpa. Tinjau setiap lokasi di bawah ini (termasuk konflik penugasan) sebelum menetapkan Fasilitator secara formal.
              </p>

              <div className="table-container" style={{ background: '#fff', borderRadius: '8px' }}>
                <table>
                  <thead>
                    <tr>
                      <th>Gedung</th>
                      <th>Lorong</th>
                      <th>Status Rekonsiliasi</th>
                      <th>Penugasan Data Lama (user.fasil_id)</th>
                      <th>Aksi</th>
                    </tr>
                  </thead>
                  <tbody>
                    {reconciliationList
                      .filter((r) => r.status !== 'TERKONFIRMASI')
                      .map((r) => (
                        <tr key={`${r.gedungId}-${r.lorong}`}>
                          <td><strong>{r.gedungNama}</strong></td>
                          <td>{r.lorong}</td>
                          <td>
                            <span className="badge-role" style={{
                              background: r.status === 'KONFLIK' ? '#fee2e2' : '#fef3c7',
                              color: r.status === 'KONFLIK' ? '#b91c1c' : '#b45309',
                              fontWeight: 700
                            }}>
                              {r.status}
                            </span>
                          </td>
                          <td style={{ fontSize: '0.78rem' }}>
                            {r.legacyAssignments?.length > 0 ? (
                              r.legacyAssignments.map((la) => (
                                <div key={la.fasilId} style={{ marginBottom: '2px' }}>
                                  <strong>{la.fasilNama} ({la.fasilNim})</strong>: {la.jumlahPenghuni} penghuni [{la.penghuniList.join(', ')}]
                                </div>
                              ))
                            ) : (
                              <span style={{ color: '#94a3b8' }}>Belum ada penghuni binaan</span>
                            )}
                            <div style={{ fontSize: '0.72rem', color: '#64748b', marginTop: '2px' }}>{r.catatan}</div>
                          </td>
                          <td>
                            <button
                              onClick={() => handleOpenAddAlokasi(r.gedungId, r.lorong, r.legacyAssignments?.[0]?.fasilId || '')}
                              className="btn btn-secondary"
                              style={{ padding: '0.3rem 0.6rem', fontSize: '0.74rem', background: '#1e3a8a', color: '#fff', border: 'none' }}
                            >
                              Konfirmasi Alokasi
                            </button>
                          </td>
                        </tr>
                      ))}
                  </tbody>
                </table>
              </div>
            </div>
          )}

          {/* --- TABEL ALOKASI FASILITATOR AKTIF (fasil_alokasi) --- */}
          <div className="card" style={{ marginBottom: '1.5rem' }}>
            <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center', marginBottom: '1rem', flexWrap: 'wrap', gap: '0.5rem' }}>
              <div>
                <h3 style={{ fontSize: '1.05rem', fontWeight: 700, margin: 0, display: 'flex', alignItems: 'center', gap: '0.5rem' }}>
                  <UserCheck size={18} color="#1e3a8a" /> Daftar Alokasi Formal Fasilitator (Multi-Lorong &amp; Multi-Gedung)
                </h3>
                <p style={{ fontSize: '0.78rem', color: '#64748b', margin: '0.2rem 0 0' }}>
                  Satu Fasilitator dapat membina beberapa lorong dan gedung; setiap pasangan (Gedung, Lorong) unik untuk 1 Fasilitator.
                </p>
              </div>
              <button
                onClick={() => handleOpenAddAlokasi()}
                className="btn btn-primary"
                style={{ padding: '0.4rem 0.85rem', fontSize: '0.78rem', background: '#1e3a8a', display: 'flex', alignItems: 'center', gap: '4px' }}
              >
                <Plus size={14} /> Tambah Alokasi
              </button>
            </div>

            <div className="table-container">
              <table>
                <thead>
                  <tr>
                    <th>No</th>
                    <th>Gedung</th>
                    <th>Lorong</th>
                    <th>Fasilitator Pembina</th>
                    <th>Aksi</th>
                  </tr>
                </thead>
                <tbody>
                  {alokasiList.length === 0 ? (
                    <tr>
                      <td colSpan="5" style={{ textAlign: 'center', color: '#94a3b8', padding: '1.5rem' }}>
                        Belum ada alokasi formal pada tabel <code>fasil_alokasi</code>. Gunakan tombol <strong>Tambah Alokasi</strong> atau panel rekonsiliasi di atas.
                      </td>
                    </tr>
                  ) : (
                    alokasiList.map((a, idx) => (
                      <tr key={a.id}>
                        <td>{idx + 1}</td>
                        <td><strong>{a.gedung?.nama || '-'}</strong></td>
                        <td><span className="badge-role" style={{ background: '#eff6ff', color: '#1d4ed8' }}>{a.lorong}</span></td>
                        <td>{a.fasil?.nama || '-'} <span style={{ color: '#64748b', fontSize: '0.75rem' }}>({a.fasil?.nim || '-'})</span></td>
                        <td>
                          <div style={{ display: 'flex', gap: '0.35rem' }}>
                            <button
                              onClick={() => handleOpenEditAlokasi(a)}
                              className="btn btn-secondary"
                              style={{ padding: '0.25rem 0.55rem', fontSize: '0.73rem' }}
                            >
                              <Edit2 size={12} /> Ubah Fasil
                            </button>
                            <button
                              onClick={() => handleDeleteAlokasi(a)}
                              className="btn btn-secondary"
                              style={{ padding: '0.25rem 0.55rem', fontSize: '0.73rem', color: '#b91c1c', borderColor: '#fecaca', background: '#fef2f2' }}
                            >
                              <Trash2 size={12} /> Lepas
                            </button>
                          </div>
                        </td>
                      </tr>
                    ))
                  )}
                </tbody>
              </table>
            </div>
          </div>
        </>
      )}

      {/* ============================================================== */}
      {/* 3. MANAJEMEN USER TAB (currentTab === 'users')                  */}
      {/* ============================================================== */}
      {currentTab === 'users' && (
        <div className="card">
        <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center', marginBottom: '1.25rem', flexWrap: 'wrap', gap: '0.75rem' }}>
          <h3 style={{ fontSize: '1.1rem', fontWeight: 700, margin: 0 }}>
            Master Data Pengguna (Penghuni & Fasil)
          </h3>

          <div style={{ display: 'flex', gap: '0.5rem' }}>
            <div style={{ position: 'relative' }}>
              <Search size={16} color="#94a3b8" style={{ position: 'absolute', left: '10px', top: '10px' }} />
              <input
                type="text"
                placeholder="Cari NIM, Nama, Email..."
                value={searchTerm}
                onChange={(e) => setSearchTerm(e.target.value)}
                style={{ padding: '0.5rem 0.5rem 0.5rem 2rem', borderRadius: '8px', border: '1px solid #cbd5e1', fontSize: '0.85rem' }}
              />
            </div>
            <select
              value={roleFilter}
              onChange={(e) => setRoleFilter(e.target.value)}
              style={{ padding: '0.5rem', borderRadius: '8px', border: '1px solid #cbd5e1', fontSize: '0.85rem' }}
            >
              <option value="">Semua Role</option>
              <option value="Penghuni">Penghuni</option>
              <option value="Fasil">Fasil</option>
              <option value="Admin">Admin</option>
            </select>
          </div>
        </div>

        <div className="table-container">
          <table>
            <thead>
              <tr>
                <th>No</th>
                <th>NIM / NIP</th>
                <th>Nama Lengkap</th>
                <th>Role</th>
                <th>Email</th>
                <th>Gedung / Kamar / Lorong</th>
                <th>Device ID Binding</th>
                <th>Status Akun</th>
                <th>Aksi Kelola</th>
              </tr>
            </thead>
            <tbody>
              {filteredUsers.length === 0 ? (
                <tr>
                  <td colSpan="9" style={{ textAlign: 'center', color: '#94a3b8', padding: '2rem' }}>
                    Tidak ada data pengguna yang cocok.
                  </td>
                </tr>
              ) : (
                filteredUsers.map((u, idx) => (
                  <tr key={u.id} style={{ opacity: u.isActive === false ? 0.6 : 1 }}>
                    <td>{idx + 1}</td>
                    <td><strong>{u.nim || '-'}</strong></td>
                    <td>{u.nama}</td>
                    <td>
                      <span className="badge-role" style={{
                        background: u.role === 'Admin' ? '#f1f5f9' : u.role === 'Fasil' ? '#fef3c7' : '#eff6ff',
                        color: u.role === 'Admin' ? '#0f172a' : u.role === 'Fasil' ? '#b45309' : '#1d4ed8'
                      }}>
                        {u.role}
                      </span>
                    </td>
                    <td style={{ fontSize: '0.8rem' }}>{u.email}</td>
                    <td style={{ fontSize: '0.8rem' }}>
                      {u.kamar ? (
                        `${u.kamar.gedung?.nama || 'Gedung A'} - ${u.kamar.noKamar} (${u.kamar.lorong || 'Lorong 1'})`
                      ) : u.lorongBinaan ? (
                        `Fasil: ${u.lorongBinaan}`
                      ) : '-'}
                    </td>
                    <td style={{ fontSize: '0.75rem', fontFamily: 'monospace' }}>
                      <div style={{ display: 'flex', flexDirection: 'column', gap: '0.3rem', alignItems: 'flex-start' }}>
                        {u.deviceId ? (
                          <span style={{ color: '#059669', fontWeight: 600 }}>🔒 Terikat: {u.deviceId}</span>
                        ) : (
                          <span style={{ color: '#94a3b8' }}>Belum Terikat</span>
                        )}
                        <div style={{ display: 'flex', gap: '0.25rem' }}>
                          <button
                            type="button"
                            onClick={() => handleOpenBindDevice(u)}
                            className="btn btn-secondary"
                            style={{ padding: '0.15rem 0.45rem', fontSize: '0.68rem', display: 'inline-flex', alignItems: 'center', gap: '3px' }}
                            title="Ikat Perangkat (Bind Device)"
                          >
                            <Smartphone size={11} /> {u.deviceId ? 'Ubah Bind' : 'Bind Device'}
                          </button>
                          {u.deviceId && (
                            <button
                              type="button"
                              onClick={() => setConfirmUnbindUser(u)}
                              className="btn btn-secondary"
                              style={{ padding: '0.15rem 0.45rem', fontSize: '0.68rem', color: '#b45309', borderColor: '#fde68a', background: '#fffbeb' }}
                              title="Lepas Ikatan Perangkat (Unbind Device)"
                            >
                              Unbind
                            </button>
                          )}
                        </div>
                      </div>
                    </td>
                    <td>
                      <div style={{ display: 'flex', alignItems: 'center', gap: '0.4rem', flexWrap: 'wrap' }}>
                        <span
                          className="badge-role"
                          style={{
                            background: u.isActive !== false ? '#ecfdf5' : '#fee2e2',
                            color: u.isActive !== false ? '#047857' : '#b91c1c',
                            fontWeight: 700
                          }}
                        >
                          {u.isActive !== false ? 'AKTIF' : 'NONAKTIF'}
                        </span>
                        <button
                          type="button"
                          onClick={() => handleRequestToggleActive(u)}
                          disabled={u.id === currentUser?.id && u.isActive !== false}
                          className="btn btn-secondary"
                          title={u.id === currentUser?.id ? 'Tidak dapat menonaktifkan akun sendiri' : (u.isActive !== false ? 'Nonaktifkan Akun' : 'Aktifkan Akun')}
                          style={{
                            padding: '0.2rem 0.5rem',
                            fontSize: '0.7rem',
                            color: u.isActive !== false ? '#b91c1c' : '#047857',
                            borderColor: u.isActive !== false ? '#fecaca' : '#a7f3d0',
                            background: u.isActive !== false ? '#fef2f2' : '#ecfdf5',
                            opacity: (u.id === currentUser?.id && u.isActive !== false) ? 0.5 : 1,
                            cursor: (u.id === currentUser?.id && u.isActive !== false) ? 'not-allowed' : 'pointer'
                          }}
                        >
                          {u.isActive !== false ? 'Nonaktifkan' : 'Aktifkan'}
                        </button>
                      </div>
                    </td>
                    <td>
                      <div style={{ display: 'flex', gap: '0.35rem' }}>
                        <button
                          onClick={() => handleOpenEditUser(u)}
                          className="btn btn-secondary"
                          style={{ padding: '0.25rem 0.5rem', fontSize: '0.75rem' }}
                          title="Edit Pengguna"
                        >
                          <Edit2 size={12} /> Edit
                        </button>
                        <button
                          onClick={() => {
                            setSelectedUserId(u.id);
                            setShowPasswordModal(true);
                          }}
                          className="btn btn-secondary"
                          style={{ padding: '0.25rem 0.5rem', fontSize: '0.75rem' }}
                          title="Reset Password"
                        >
                          <Key size={12} /> Reset
                        </button>
                      </div>
                    </td>
                  </tr>
                ))
              )}
            </tbody>
          </table>
        </div>
      </div>
      )}

      {/* --- ADD / EDIT USER MODAL --- */}
      {showUserModal && (
        <div style={{
          position: 'fixed',
          top: 0,
          left: 0,
          right: 0,
          bottom: 0,
          backgroundColor: 'rgba(15, 23, 42, 0.75)',
          zIndex: 1000,
          display: 'flex',
          alignItems: 'center',
          justifyContent: 'center',
          padding: '1rem'
        }}>
          <div style={{ background: '#fff', borderRadius: '16px', maxWidth: '580px', width: '100%', overflow: 'hidden' }}>
            <div style={{ background: '#0f172a', color: '#fff', padding: '1rem 1.5rem', display: 'flex', justifyContent: 'space-between', alignItems: 'center' }}>
              <h3 style={{ margin: 0, fontSize: '1.1rem', fontWeight: 700 }}>
                {editingUser ? '✏️ Edit Data Pengguna' : '➕ Tambah Pengguna Baru'}
              </h3>
              <button onClick={() => setShowUserModal(false)} style={{ background: 'transparent', border: 'none', color: '#fff', cursor: 'pointer' }}>
                <X size={20} />
              </button>
            </div>

            <form onSubmit={handleSaveUser} style={{ padding: '1.5rem', maxHeight: '500px', overflowY: 'auto' }}>
              <div style={{ display: 'grid', gridTemplateColumns: '1fr 1fr', gap: '0.75rem', marginBottom: '1rem' }}>
                <div>
                  <label style={{ display: 'block', fontSize: '0.8rem', fontWeight: 600, marginBottom: '0.25rem' }}>NIM / NIP</label>
                  <input
                    type="text"
                    value={userForm.nim}
                    onChange={(e) => setUserForm({ ...userForm, nim: e.target.value })}
                    required
                    style={{ width: '100%', padding: '0.5rem', borderRadius: '6px', border: '1px solid #cbd5e1' }}
                  />
                </div>
                <div>
                  <label style={{ display: 'block', fontSize: '0.8rem', fontWeight: 600, marginBottom: '0.25rem' }}>Role</label>
                  <select
                    value={userForm.role}
                    onChange={(e) => setUserForm({ ...userForm, role: e.target.value })}
                    style={{ width: '100%', padding: '0.5rem', borderRadius: '6px', border: '1px solid #cbd5e1' }}
                  >
                    <option value="Penghuni">Penghuni</option>
                    <option value="Fasil">Fasil</option>
                    <option value="Admin">Admin</option>
                  </select>
                </div>
              </div>

              <div style={{ marginBottom: '1rem' }}>
                <label style={{ display: 'block', fontSize: '0.8rem', fontWeight: 600, marginBottom: '0.25rem' }}>Nama Lengkap</label>
                <input
                  type="text"
                  value={userForm.nama}
                  onChange={(e) => setUserForm({ ...userForm, nama: e.target.value })}
                  required
                  style={{ width: '100%', padding: '0.5rem', borderRadius: '6px', border: '1px solid #cbd5e1' }}
                />
              </div>

              <div style={{ display: 'grid', gridTemplateColumns: '1fr 1fr', gap: '0.75rem', marginBottom: '1rem' }}>
                <div>
                  <label style={{ display: 'block', fontSize: '0.8rem', fontWeight: 600, marginBottom: '0.25rem' }}>Email UNAND</label>
                  <input
                    type="email"
                    value={userForm.email}
                    onChange={(e) => setUserForm({ ...userForm, email: e.target.value })}
                    required
                    style={{ width: '100%', padding: '0.5rem', borderRadius: '6px', border: '1px solid #cbd5e1' }}
                  />
                </div>
                <div>
                  <label style={{ display: 'block', fontSize: '0.8rem', fontWeight: 600, marginBottom: '0.25rem' }}>Kata Sandi (Opsional saat Edit)</label>
                  <input
                    type="password"
                    value={userForm.password}
                    onChange={(e) => setUserForm({ ...userForm, password: e.target.value })}
                    required={!editingUser}
                    minLength={!editingUser ? 6 : undefined}
                    placeholder={editingUser ? 'Biarkan kosong jika tidak diubah' : 'Minimal 6 karakter'}
                    style={{ width: '100%', padding: '0.5rem', borderRadius: '6px', border: '1px solid #cbd5e1' }}
                  />
                </div>
              </div>

              {userForm.role === 'Penghuni' && (
                <div style={{ display: 'grid', gridTemplateColumns: '1fr 1fr', gap: '0.75rem', marginBottom: '1rem' }}>
                  <div>
                    <label style={{ display: 'block', fontSize: '0.8rem', fontWeight: 600, marginBottom: '0.25rem' }}>Alokasi Kamar</label>
                    <select
                      value={userForm.kamarId}
                      onChange={(e) => setUserForm({ ...userForm, kamarId: e.target.value })}
                      style={{ width: '100%', padding: '0.5rem', borderRadius: '6px', border: '1px solid #cbd5e1' }}
                    >
                      <option value="">Pilih Kamar...</option>
                      {kamarList.map((k) => (
                        <option key={k.id} value={k.id}>
                          {k.noKamar} - {k.gedung?.nama} ({k.lorong})
                        </option>
                      ))}
                    </select>
                  </div>
                  <div>
                    <label style={{ display: 'block', fontSize: '0.8rem', fontWeight: 600, marginBottom: '0.25rem' }}>Fasilitator Pembina</label>
                    <select
                      value={userForm.fasilId}
                      onChange={(e) => setUserForm({ ...userForm, fasilId: e.target.value })}
                      style={{ width: '100%', padding: '0.5rem', borderRadius: '6px', border: '1px solid #cbd5e1' }}
                    >
                      <option value="">Pilih Fasil...</option>
                      {users.filter((u) => u.role === 'Fasil').map((f) => (
                        <option key={f.id} value={f.id}>{f.nama} ({f.nim || 'Fasil'})</option>
                      ))}
                    </select>
                  </div>
                </div>
              )}

              <div style={{ marginBottom: '1.5rem' }}>
                <label style={{ display: 'block', fontSize: '0.8rem', fontWeight: 600, marginBottom: '0.25rem' }}>Device ID Binding (Single-Device Lock)</label>
                <input
                  type="text"
                  value={userForm.deviceId}
                  onChange={(e) => setUserForm({ ...userForm, deviceId: e.target.value })}
                  placeholder="Kosongkan untuk mengizinkan binding otomatis pada perangkat pertama"
                  style={{ width: '100%', padding: '0.5rem', borderRadius: '6px', border: '1px solid #cbd5e1', fontFamily: 'monospace' }}
                />
              </div>

              <div style={{ display: 'flex', justifyContent: 'flex-end', gap: '0.75rem' }}>
                <button type="button" onClick={() => setShowUserModal(false)} className="btn btn-secondary">
                  Batal
                </button>
                <button type="submit" className="btn btn-primary" style={{ background: '#047857' }}>
                  Simpan Pengguna
                </button>
              </div>
            </form>
          </div>
        </div>
      )}

      {/* --- RESET PASSWORD MODAL --- */}
      {showPasswordModal && (
        <div style={{
          position: 'fixed',
          top: 0,
          left: 0,
          right: 0,
          bottom: 0,
          backgroundColor: 'rgba(15, 23, 42, 0.75)',
          zIndex: 1000,
          display: 'flex',
          alignItems: 'center',
          justifyContent: 'center',
          padding: '1rem'
        }}>
          <div style={{ background: '#fff', borderRadius: '16px', maxWidth: '440px', width: '100%', overflow: 'hidden' }}>
            <div style={{ background: '#0f172a', color: '#fff', padding: '1rem 1.5rem', display: 'flex', justifyContent: 'space-between', alignItems: 'center' }}>
              <h3 style={{ margin: 0, fontSize: '1rem', fontWeight: 700 }}>🔑 Reset Kata Sandi Pengguna</h3>
              <button onClick={() => setShowPasswordModal(false)} style={{ background: 'transparent', border: 'none', color: '#fff', cursor: 'pointer' }}>
                <X size={20} />
              </button>
            </div>
            <form onSubmit={handleResetPassword} style={{ padding: '1.5rem' }}>
              <div style={{ marginBottom: '1.25rem' }}>
                <label style={{ display: 'block', fontSize: '0.85rem', fontWeight: 600, marginBottom: '0.35rem' }}>
                  Kata Sandi Baru
                </label>
                <input
                  type="password"
                  value={newPassword}
                  onChange={(e) => setNewPassword(e.target.value)}
                  placeholder="Masukkan kata sandi baru"
                  required
                  style={{ width: '100%', padding: '0.65rem', borderRadius: '8px', border: '1px solid #cbd5e1' }}
                />
              </div>
              <div style={{ display: 'flex', justifyContent: 'flex-end', gap: '0.75rem' }}>
                <button type="button" onClick={() => setShowPasswordModal(false)} className="btn btn-secondary">
                  Batal
                </button>
                <button type="submit" className="btn btn-primary" style={{ background: '#2563eb' }}>
                  Reset Kata Sandi
                </button>
              </div>
            </form>
          </div>
        </div>
      )}

      {/* --- MASS EXCEL IMPORT MODAL --- */}
      {showImportModal && (
        <div style={{
          position: 'fixed',
          top: 0,
          left: 0,
          right: 0,
          bottom: 0,
          backgroundColor: 'rgba(15, 23, 42, 0.75)',
          zIndex: 1000,
          display: 'flex',
          alignItems: 'center',
          justifyContent: 'center',
          padding: '1rem'
        }}>
          <div style={{ background: '#fff', borderRadius: '16px', maxWidth: '480px', width: '100%', overflow: 'hidden' }}>
            <div style={{ background: '#047857', color: '#fff', padding: '1rem 1.5rem', display: 'flex', justifyContent: 'space-between', alignItems: 'center' }}>
              <h3 style={{ margin: 0, fontSize: '1.1rem', fontWeight: 700 }}>📊 Impor Massal Data Mahasiswa (.xlsx)</h3>
              <button onClick={() => setShowImportModal(false)} style={{ background: 'transparent', border: 'none', color: '#fff', cursor: 'pointer' }}>
                <X size={20} />
              </button>
            </div>
            <form onSubmit={handleImportExcel} style={{ padding: '1.5rem' }}>
              <p style={{ fontSize: '0.85rem', color: '#475569', marginBottom: '1rem' }}>
                Pilih file template Excel (.xlsx) berisi daftar mahasiswa. Kolom yang dibaca: <code>NIM, Nama, Asal, L/P, Email</code>.
              </p>
              <input
                type="file"
                accept=".xlsx, .xls"
                onChange={(e) => setImportFile(e.target.files[0])}
                required
                style={{ width: '100%', marginBottom: '1.5rem' }}
              />
              <div style={{ display: 'flex', justifyContent: 'flex-end', gap: '0.75rem' }}>
                <button type="button" onClick={() => setShowImportModal(false)} className="btn btn-secondary">
                  Batal
                </button>
                <button type="submit" className="btn btn-primary" style={{ background: '#047857' }}>
                  Unggah & Impor Sekarang
                </button>
              </div>
            </form>
          </div>
        </div>
      )}

      {/* --- BIND DEVICE MODAL --- */}
      {bindDeviceUser && (
        <div style={{
          position: 'fixed', top: 0, left: 0, right: 0, bottom: 0,
          backgroundColor: 'rgba(15, 23, 42, 0.75)', zIndex: 1100,
          display: 'flex', alignItems: 'center', justifyContent: 'center', padding: '1rem'
        }}>
          <div style={{ background: '#fff', borderRadius: '16px', maxWidth: '440px', width: '100%', overflow: 'hidden' }}>
            <div style={{ background: '#1e3a8a', color: '#fff', padding: '1rem 1.5rem', display: 'flex', justifyContent: 'space-between', alignItems: 'center' }}>
              <h3 style={{ margin: 0, fontSize: '1rem', fontWeight: 700, display: 'flex', alignItems: 'center', gap: '0.45rem' }}>
                <Smartphone size={18} /> Bind Device Pengguna
              </h3>
              <button onClick={() => setBindDeviceUser(null)} style={{ background: 'transparent', border: 'none', color: '#fff', cursor: 'pointer' }}>
                <X size={20} />
              </button>
            </div>
            <form onSubmit={handleConfirmBindDevice} style={{ padding: '1.5rem' }}>
              <p style={{ fontSize: '0.84rem', color: '#334155', marginTop: 0 }}>
                Mengikat perangkat untuk <strong>{bindDeviceUser.nama}</strong> ({bindDeviceUser.nim || bindDeviceUser.email}).
              </p>
              <div style={{ marginBottom: '1.25rem' }}>
                <label style={{ display: 'block', fontSize: '0.82rem', fontWeight: 600, marginBottom: '0.35rem' }}>
                  Device ID Perangkat
                </label>
                <input
                  type="text"
                  value={bindDeviceInput}
                  onChange={(e) => setBindDeviceInput(e.target.value)}
                  placeholder="Contoh: ANDROID_ID_A1B2C3D4"
                  required
                  style={{ width: '100%', padding: '0.6rem', borderRadius: '8px', border: '1px solid #cbd5e1', fontFamily: 'monospace', boxSizing: 'border-box' }}
                />
              </div>
              <div style={{ display: 'flex', justifyContent: 'flex-end', gap: '0.75rem' }}>
                <button type="button" onClick={() => setBindDeviceUser(null)} className="btn btn-secondary">Batal</button>
                <button type="submit" className="btn btn-primary" style={{ background: '#1e3a8a', fontWeight: 700 }}>Simpan Bind Device</button>
              </div>
            </form>
          </div>
        </div>
      )}

      {/* --- CONFIRM UNBIND DEVICE MODAL --- */}
      {confirmUnbindUser && (
        <div style={{
          position: 'fixed', top: 0, left: 0, right: 0, bottom: 0,
          backgroundColor: 'rgba(15, 23, 42, 0.75)', zIndex: 1100,
          display: 'flex', alignItems: 'center', justifyContent: 'center', padding: '1rem'
        }}>
          <div style={{ background: '#fff', borderRadius: '16px', maxWidth: '440px', width: '100%', overflow: 'hidden' }}>
            <div style={{ background: '#b45309', color: '#fff', padding: '1rem 1.5rem', display: 'flex', justifyContent: 'space-between', alignItems: 'center' }}>
              <h3 style={{ margin: 0, fontSize: '1rem', fontWeight: 700 }}>🔓 Konfirmasi Unbind Device</h3>
              <button onClick={() => setConfirmUnbindUser(null)} style={{ background: 'transparent', border: 'none', color: '#fff', cursor: 'pointer' }}>
                <X size={20} />
              </button>
            </div>
            <div style={{ padding: '1.5rem' }}>
              <p style={{ fontSize: '0.86rem', color: '#1e293b', marginTop: 0 }}>
                Lepas ikatan perangkat <code>{confirmUnbindUser.deviceId}</code> dari akun <strong>{confirmUnbindUser.nama}</strong>?
              </p>
              <p style={{ fontSize: '0.78rem', color: '#64748b', marginBottom: '1.4rem' }}>
                Tindakan ini tidak mengubah kata sandi pengguna. Setelah dilepas, akun dapat diikat ulang pada perangkat baru.
              </p>
              <div style={{ display: 'flex', justifyContent: 'flex-end', gap: '0.75rem' }}>
                <button type="button" onClick={() => setConfirmUnbindUser(null)} className="btn btn-secondary">Batal</button>
                <button type="button" onClick={handleConfirmUnbindDevice} className="btn btn-primary" style={{ background: '#b45309', fontWeight: 700 }}>
                  Ya, Lepas Ikatan
                </button>
              </div>
            </div>
          </div>
        </div>
      )}

      {/* --- CONFIRM DEACTIVATE ACCOUNT MODAL --- */}
      {confirmToggleUser && (
        <div style={{
          position: 'fixed', top: 0, left: 0, right: 0, bottom: 0,
          backgroundColor: 'rgba(15, 23, 42, 0.75)', zIndex: 1100,
          display: 'flex', alignItems: 'center', justifyContent: 'center', padding: '1rem'
        }}>
          <div style={{ background: '#fff', borderRadius: '16px', maxWidth: '460px', width: '100%', overflow: 'hidden' }}>
            <div style={{ background: '#b91c1c', color: '#fff', padding: '1rem 1.5rem', display: 'flex', justifyContent: 'space-between', alignItems: 'center' }}>
              <h3 style={{ margin: 0, fontSize: '1rem', fontWeight: 700 }}>⚠️ Konfirmasi Penonaktifan Akun</h3>
              <button onClick={() => setConfirmToggleUser(null)} style={{ background: 'transparent', border: 'none', color: '#fff', cursor: 'pointer' }}>
                <X size={20} />
              </button>
            </div>
            <div style={{ padding: '1.5rem' }}>
              <p style={{ fontSize: '0.88rem', color: '#1e293b', marginTop: 0 }}>
                Apakah Anda yakin ingin menonaktifkan akun <strong>{confirmToggleUser.nama}</strong> ({confirmToggleUser.nim || confirmToggleUser.email})?
              </p>
              <p style={{ fontSize: '0.8rem', color: '#64748b', marginBottom: '1.5rem' }}>
                Pengguna yang dinonaktifkan tidak dapat login dan seluruh token JWT lama yang masih aktif akan langsung ditolak (401 Unauthorized).
              </p>
              <div style={{ display: 'flex', justifyContent: 'flex-end', gap: '0.75rem' }}>
                <button type="button" onClick={() => setConfirmToggleUser(null)} className="btn btn-secondary">
                  Batal
                </button>
                <button
                  type="button"
                  onClick={() => executeToggleActive(confirmToggleUser)}
                  className="btn btn-danger"
                  style={{ background: '#b91c1c', color: '#fff', fontWeight: 700 }}
                >
                  Ya, Nonaktifkan
                </button>
              </div>
            </div>
          </div>
        </div>
      )}

      {/* --- ADD / EDIT GEDUNG MODAL --- */}
      {showGedungModal && (
        <div style={{
          position: 'fixed', top: 0, left: 0, right: 0, bottom: 0,
          backgroundColor: 'rgba(15, 23, 42, 0.75)', zIndex: 1000,
          display: 'flex', alignItems: 'center', justifyContent: 'center', padding: '1rem'
        }}>
          <div style={{ background: '#fff', borderRadius: '16px', maxWidth: '500px', width: '100%', overflow: 'hidden' }}>
            <div style={{ background: '#047857', color: '#fff', padding: '1rem 1.5rem', display: 'flex', justifyContent: 'space-between', alignItems: 'center' }}>
              <h3 style={{ margin: 0, fontSize: '1.05rem', fontWeight: 700 }}>
                {editingGedung ? '✏️ Edit Data Gedung' : '🏢 Tambah Gedung Baru'}
              </h3>
              <button onClick={() => setShowGedungModal(false)} style={{ background: 'transparent', border: 'none', color: '#fff', cursor: 'pointer' }}>
                <X size={20} />
              </button>
            </div>
            <form onSubmit={handleSaveGedung} style={{ padding: '1.5rem' }}>
              <div style={{ marginBottom: '1rem' }}>
                <label style={{ display: 'block', fontSize: '0.82rem', fontWeight: 600, marginBottom: '0.3rem' }}>Nama Gedung</label>
                <input
                  type="text"
                  value={gedungForm.nama}
                  onChange={(e) => setGedungForm({ ...gedungForm, nama: e.target.value })}
                  placeholder="Contoh: Gedung Asrama Putra C"
                  required
                  style={{ width: '100%', padding: '0.6rem', borderRadius: '8px', border: '1px solid #cbd5e1' }}
                />
              </div>
              <div style={{ display: 'grid', gridTemplateColumns: '1fr 1fr', gap: '0.75rem', marginBottom: '1rem' }}>
                <div>
                  <label style={{ display: 'block', fontSize: '0.82rem', fontWeight: 600, marginBottom: '0.3rem' }}>Latitude (-90 s/d 90)</label>
                  <input
                    type="number"
                    step="0.00000001"
                    min="-90"
                    max="90"
                    value={gedungForm.latitude}
                    onChange={(e) => setGedungForm({ ...gedungForm, latitude: e.target.value })}
                    placeholder="-0.914231"
                    required
                    style={{ width: '100%', padding: '0.6rem', borderRadius: '8px', border: '1px solid #cbd5e1' }}
                  />
                </div>
                <div>
                  <label style={{ display: 'block', fontSize: '0.82rem', fontWeight: 600, marginBottom: '0.3rem' }}>Longitude (-180 s/d 180)</label>
                  <input
                    type="number"
                    step="0.00000001"
                    min="-180"
                    max="180"
                    value={gedungForm.longitude}
                    onChange={(e) => setGedungForm({ ...gedungForm, longitude: e.target.value })}
                    placeholder="100.466012"
                    required
                    style={{ width: '100%', padding: '0.6rem', borderRadius: '8px', border: '1px solid #cbd5e1' }}
                  />
                </div>
              </div>
              <div style={{ display: 'grid', gridTemplateColumns: '1fr 1fr', gap: '0.75rem', marginBottom: '1.5rem' }}>
                <div>
                  <label style={{ display: 'block', fontSize: '0.82rem', fontWeight: 600, marginBottom: '0.3rem' }}>Radius Geofence (Meter)</label>
                  <input
                    type="number"
                    min="1"
                    max="5000"
                    value={gedungForm.radiusMeter}
                    onChange={(e) => setGedungForm({ ...gedungForm, radiusMeter: e.target.value })}
                    required
                    style={{ width: '100%', padding: '0.6rem', borderRadius: '8px', border: '1px solid #cbd5e1' }}
                  />
                </div>
                <div>
                  <label style={{ display: 'block', fontSize: '0.82rem', fontWeight: 600, marginBottom: '0.3rem' }}>Wi-Fi BSSID (Opsional)</label>
                  <input
                    type="text"
                    value={gedungForm.wifiBssid}
                    onChange={(e) => setGedungForm({ ...gedungForm, wifiBssid: e.target.value })}
                    placeholder="00:1a:2b:3c:4d:5e"
                    style={{ width: '100%', padding: '0.6rem', borderRadius: '8px', border: '1px solid #cbd5e1' }}
                  />
                </div>
              </div>
              <div style={{ display: 'flex', justifyContent: 'flex-end', gap: '0.75rem' }}>
                <button type="button" onClick={() => setShowGedungModal(false)} className="btn btn-secondary">Batal</button>
                <button type="submit" className="btn btn-primary" style={{ background: '#047857' }}>Simpan Gedung</button>
              </div>
            </form>
          </div>
        </div>
      )}

      {/* --- ADD / EDIT KAMAR MODAL --- */}
      {showKamarModal && (
        <div style={{
          position: 'fixed', top: 0, left: 0, right: 0, bottom: 0,
          backgroundColor: 'rgba(15, 23, 42, 0.75)', zIndex: 1000,
          display: 'flex', alignItems: 'center', justifyContent: 'center', padding: '1rem'
        }}>
          <div style={{ background: '#fff', borderRadius: '16px', maxWidth: '480px', width: '100%', overflow: 'hidden' }}>
            <div style={{ background: '#0f172a', color: '#fff', padding: '1rem 1.5rem', display: 'flex', justifyContent: 'space-between', alignItems: 'center' }}>
              <h3 style={{ margin: 0, fontSize: '1.05rem', fontWeight: 700 }}>
                {editingKamar ? '✏️ Edit Data Kamar' : '🚪 Tambah Kamar Baru'}
              </h3>
              <button onClick={() => setShowKamarModal(false)} style={{ background: 'transparent', border: 'none', color: '#fff', cursor: 'pointer' }}>
                <X size={20} />
              </button>
            </div>
            <form onSubmit={handleSaveKamar} style={{ padding: '1.5rem' }}>
              <div style={{ marginBottom: '1rem' }}>
                <label style={{ display: 'block', fontSize: '0.82rem', fontWeight: 600, marginBottom: '0.3rem' }}>Gedung</label>
                <select
                  value={kamarForm.gedungId}
                  onChange={(e) => setKamarForm({ ...kamarForm, gedungId: e.target.value })}
                  required
                  style={{ width: '100%', padding: '0.6rem', borderRadius: '8px', border: '1px solid #cbd5e1' }}
                >
                  <option value="">Pilih Gedung...</option>
                  {gedungList.map((g) => (
                    <option key={g.id} value={g.id}>{g.nama}</option>
                  ))}
                </select>
              </div>
              <div style={{ display: 'grid', gridTemplateColumns: '1fr 1fr', gap: '0.75rem', marginBottom: '1rem' }}>
                <div>
                  <label style={{ display: 'block', fontSize: '0.82rem', fontWeight: 600, marginBottom: '0.3rem' }}>Nomor Kamar</label>
                  <input
                    type="text"
                    value={kamarForm.noKamar}
                    onChange={(e) => setKamarForm({ ...kamarForm, noKamar: e.target.value })}
                    placeholder="Contoh: A.102"
                    required
                    style={{ width: '100%', padding: '0.6rem', borderRadius: '8px', border: '1px solid #cbd5e1' }}
                  />
                </div>
                <div>
                  <label style={{ display: 'block', fontSize: '0.82rem', fontWeight: 600, marginBottom: '0.3rem' }}>Lantai</label>
                  <input
                    type="number"
                    min="1"
                    value={kamarForm.lantai}
                    onChange={(e) => setKamarForm({ ...kamarForm, lantai: e.target.value })}
                    required
                    style={{ width: '100%', padding: '0.6rem', borderRadius: '8px', border: '1px solid #cbd5e1' }}
                  />
                </div>
              </div>
              <div style={{ marginBottom: '1.5rem' }}>
                <label style={{ display: 'block', fontSize: '0.82rem', fontWeight: 600, marginBottom: '0.3rem' }}>Nama Lorong</label>
                <input
                  type="text"
                  value={kamarForm.lorong}
                  onChange={(e) => setKamarForm({ ...kamarForm, lorong: e.target.value })}
                  placeholder="Contoh: Lorong 1 / Lorong Melati"
                  required
                  style={{ width: '100%', padding: '0.6rem', borderRadius: '8px', border: '1px solid #cbd5e1' }}
                />
              </div>
              <div style={{ display: 'flex', justifyContent: 'flex-end', gap: '0.75rem' }}>
                <button type="button" onClick={() => setShowKamarModal(false)} className="btn btn-secondary">Batal</button>
                <button type="submit" className="btn btn-primary" style={{ background: '#047857' }}>Simpan Kamar</button>
              </div>
            </form>
          </div>
        </div>
      )}

      {/* --- ASSIGN / EDIT FASIL ALOKASI MODAL (DROPDOWN MASTER DATA VALID) --- */}
      {showAssignFasilModal && (
        <div style={{
          position: 'fixed',
          top: 0,
          left: 0,
          right: 0,
          bottom: 0,
          backgroundColor: 'rgba(15, 23, 42, 0.75)',
          zIndex: 1000,
          display: 'flex',
          alignItems: 'center',
          justifyContent: 'center',
          padding: '1rem'
        }}>
          <div style={{ background: '#fff', borderRadius: '16px', maxWidth: '500px', width: '100%', overflow: 'hidden' }}>
            <div style={{ background: '#1e3a8a', color: '#fff', padding: '1rem 1.5rem', display: 'flex', justifyContent: 'space-between', alignItems: 'center' }}>
              <h3 style={{ margin: 0, fontSize: '1.05rem', fontWeight: 700 }}>
                {editingAlokasi ? '✏️ Ubah Fasilitator Pembina Lorong' : '📍 Alokasi Fasilitator ke Gedung & Lorong'}
              </h3>
              <button onClick={() => setShowAssignFasilModal(false)} style={{ background: 'transparent', border: 'none', color: '#fff', cursor: 'pointer' }}>
                <X size={20} />
              </button>
            </div>
            <form onSubmit={handleAssignFasil} style={{ padding: '1.5rem' }}>
              <div style={{ marginBottom: '1rem' }}>
                <label style={{ display: 'block', fontSize: '0.85rem', fontWeight: 600, marginBottom: '0.35rem' }}>
                  Pilih Gedung (Master Data)
                </label>
                <select
                  value={selectedGedungId}
                  onChange={(e) => handleSelectedGedungChange(e.target.value)}
                  disabled={Boolean(editingAlokasi)}
                  required
                  style={{ width: '100%', padding: '0.65rem', borderRadius: '8px', border: '1px solid #cbd5e1' }}
                >
                  <option value="">Pilih Gedung...</option>
                  {gedungList.map((g) => (
                    <option key={g.id} value={g.id}>{g.nama}</option>
                  ))}
                </select>
              </div>

              <div style={{ marginBottom: '1rem' }}>
                <label style={{ display: 'block', fontSize: '0.85rem', fontWeight: 600, marginBottom: '0.35rem' }}>
                  Pilih Lorong (Terdaftar di Kamar Gedung Terpilih)
                </label>
                <select
                  value={assignedLorong}
                  onChange={(e) => {
                    setAssignedLorong(e.target.value);
                    setConfirmReconcile(false);
                  }}
                  disabled={Boolean(editingAlokasi) || !selectedGedungId}
                  required
                  style={{ width: '100%', padding: '0.65rem', borderRadius: '8px', border: '1px solid #cbd5e1' }}
                >
                  <option value="">Pilih Lorong...</option>
                  {getLorongOptionsForGedung(selectedGedungId).map((lor) => (
                    <option key={lor} value={lor}>{lor}</option>
                  ))}
                </select>
                {selectedGedungId && getLorongOptionsForGedung(selectedGedungId).length === 0 && (
                  <div style={{ fontSize: '0.74rem', color: '#b91c1c', marginTop: '4px' }}>
                    Belum ada kamar/lorong terdaftar pada gedung ini. Tambahkan kamar terlebih dahulu.
                  </div>
                )}
              </div>

              <div style={{ marginBottom: '1rem' }}>
                <label style={{ display: 'block', fontSize: '0.85rem', fontWeight: 600, marginBottom: '0.35rem' }}>
                  Pilih Fasilitator Aktif
                </label>
                <select
                  value={selectedFasilId}
                  onChange={(e) => setSelectedFasilId(e.target.value)}
                  required
                  style={{ width: '100%', padding: '0.65rem', borderRadius: '8px', border: '1px solid #cbd5e1' }}
                >
                  <option value="">Pilih Fasil...</option>
                  {users.filter((u) => u.role === 'Fasil' && u.isActive !== false).map((f) => (
                    <option key={f.id} value={f.id}>{f.nama} ({f.nim || 'Fasil'})</option>
                  ))}
                </select>
              </div>

              {currentSelectedRecon && currentSelectedRecon.status === 'KONFLIK' && (
                <div style={{ marginBottom: '1.25rem', padding: '0.75rem', borderRadius: '8px', background: '#fef2f2', border: '1px solid #fecaca', fontSize: '0.78rem', color: '#991b1b' }}>
                  <div style={{ fontWeight: 700, marginBottom: '0.35rem' }}>⚠️ Terdeteksi Konflik Penugasan Lama:</div>
                  {currentSelectedRecon.legacyAssignments?.map((la) => (
                    <div key={la.fasilId}>• {la.fasilNama}: {la.jumlahPenghuni} penghuni ({la.penghuniList.join(', ')})</div>
                  ))}
                  <label style={{ display: 'flex', alignItems: 'center', gap: '0.5rem', marginTop: '0.6rem', fontWeight: 600, cursor: 'pointer', color: '#7f1d1d' }}>
                    <input
                      type="checkbox"
                      checked={confirmReconcile}
                      onChange={(e) => setConfirmReconcile(e.target.checked)}
                    />
                    Saya mengonfirmasi penyelarasan seluruh penghuni di lorong ini ke Fasilitator terpilih.
                  </label>
                </div>
              )}

              <div style={{ display: 'flex', justifyContent: 'flex-end', gap: '0.75rem' }}>
                <button type="button" onClick={() => setShowAssignFasilModal(false)} className="btn btn-secondary">
                  Batal
                </button>
                <button type="submit" className="btn btn-primary" style={{ background: '#1e3a8a' }}>
                  {editingAlokasi ? 'Simpan Perubahan Alokasi' : 'Simpan Alokasi'}
                </button>
              </div>
            </form>
          </div>
        </div>
      )}
    </div>
  );
};

export default DashboardAdmin;
