import React, { useState, useEffect } from 'react';
import { useAuth } from '../contexts/AuthContext';
import { authService } from '../services/api';
import { User as UserIcon, Lock, Shield, Building, Smartphone, CheckCircle2, AlertCircle } from 'lucide-react';

const ProfilePage = () => {
  const { user, updateUserProfileState, logoutUser } = useAuth();
  const [profile, setProfile] = useState(user);
  const [wilayahBinaan, setWilayahBinaan] = useState(null);
  const [nama, setNama] = useState(user?.nama || '');
  const [asal, setAsal] = useState(user?.asal || '');
  const [jenisKelamin, setJenisKelamin] = useState(user?.jenisKelamin || 'L');

  const [oldPassword, setOldPassword] = useState('');
  const [newPassword, setNewPassword] = useState('');
  const [confirmPassword, setConfirmPassword] = useState('');

  const [savingProfile, setSavingProfile] = useState(false);
  const [savingPassword, setSavingPassword] = useState(false);
  const [profileMsg, setProfileMsg] = useState({ type: '', text: '' });
  const [passwordMsg, setPasswordMsg] = useState({ type: '', text: '' });

  useEffect(() => {
    const loadProfile = async () => {
      try {
        const res = await authService.getMe();
        if (res.success && res.data) {
          setProfile(res.data);
          setNama(res.data.nama || '');
          setAsal(res.data.asal || '');
          setJenisKelamin(res.data.jenisKelamin || 'L');
        }
        if (user?.role === 'Fasil') {
          const alokasiRes = await authService.getMyAlokasi();
          if (alokasiRes.success) {
            setWilayahBinaan(alokasiRes.data);
          }
        }
      } catch (err) {
        console.error(err);
      }
    };
    loadProfile();
  }, [user?.role]);

  const handleUpdateProfile = async (e) => {
    e.preventDefault();
    setProfileMsg({ type: '', text: '' });
    if (!nama.trim()) {
      setProfileMsg({ type: 'error', text: 'Nama lengkap wajib diisi.' });
      return;
    }
    setSavingProfile(true);
    try {
      const res = await authService.updateProfile({
        nama: nama.trim(),
        asal: asal.trim(),
        jenisKelamin,
      });
      if (res.success && res.data) {
        setProfile(res.data);
        updateUserProfileState(res.data);
        setProfileMsg({ type: 'success', text: res.message || 'Profil berhasil diperbarui!' });
      }
    } catch (err) {
      setProfileMsg({
        type: 'error',
        text: err.response?.data?.message || 'Gagal memperbarui profil.',
      });
    } finally {
      setSavingProfile(false);
    }
  };

  const handleChangePassword = async (e) => {
    e.preventDefault();
    setPasswordMsg({ type: '', text: '' });
    if (newPassword.length < 6) {
      setPasswordMsg({ type: 'error', text: 'Kata sandi baru minimal 6 karakter.' });
      return;
    }
    if (newPassword !== confirmPassword) {
      setPasswordMsg({ type: 'error', text: 'Konfirmasi kata sandi baru tidak cocok.' });
      return;
    }

    setSavingPassword(true);
    try {
      const res = await authService.changePassword(oldPassword, newPassword);
      if (res.success) {
        setPasswordMsg({
          type: 'success',
          text: res.message || 'Kata sandi berhasil diperbarui! Anda akan diarahkan untuk login kembali.',
        });
        setOldPassword('');
        setNewPassword('');
        setConfirmPassword('');
        setTimeout(() => {
          logoutUser();
        }, 1800);
      }
    } catch (err) {
      setPasswordMsg({
        type: 'error',
        text: err.response?.data?.message || 'Gagal mengubah kata sandi.',
      });
    } finally {
      setSavingPassword(false);
    }
  };

  return (
    <div>
      {/* Header Banner */}
      <div className="card" style={{
        marginBottom: '1.5rem',
        background: 'linear-gradient(135deg, #0f172a 0%, #1e3a8a 100%)',
        color: '#fff',
        border: 'none',
        borderRadius: '16px'
      }}>
        <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center', flexWrap: 'wrap', gap: '1rem' }}>
          <div>
            <span style={{ background: '#fbbf24', color: '#0f172a', fontSize: '0.72rem', fontWeight: 800, padding: '2px 8px', borderRadius: '4px' }}>
              PROFIL AKUN PENGGUNA • {(profile?.role || user?.role || '').toUpperCase()}
            </span>
            <h1 style={{ fontSize: '1.5rem', fontWeight: 800, margin: '0.5rem 0 0.25rem' }}>
              {profile?.nama || user?.nama}
            </h1>
            <p style={{ fontSize: '0.85rem', color: '#cbd5e1', margin: 0 }}>
              {profile?.nim ? `NIM/NIP: ${profile.nim} • ` : ''}{profile?.email || user?.email}
            </p>
          </div>
          <span className="badge-role" style={{ background: '#ecfdf5', color: '#047857', fontWeight: 700, padding: '0.35rem 0.85rem' }}>
            Status: {profile?.isActive !== false ? 'AKTIF' : 'NONAKTIF'}
          </span>
        </div>
      </div>

      {/* Ringkasan Informasi Terkunci (Sesuai Role) */}
      <div className="card" style={{ marginBottom: '1.5rem' }}>
        <h3 style={{ fontSize: '1rem', fontWeight: 700, marginTop: 0, marginBottom: '1rem', display: 'flex', alignItems: 'center', gap: '0.5rem' }}>
          <Shield size={18} color="#1e3a8a" /> Informasi Akun Terdaftar (Hanya Dapat Diubah Administrator)
        </h3>
        <div style={{ display: 'grid', gridTemplateColumns: 'repeat(auto-fit, minmax(220px, 1fr))', gap: '0.85rem', fontSize: '0.84rem' }}>
          <div style={{ background: '#f8fafc', padding: '0.75rem', borderRadius: '8px', border: '1px solid #e2e8f0' }}>
            <div style={{ fontSize: '0.72rem', color: '#64748b' }}>NIM / NIP</div>
            <div style={{ fontWeight: 700, color: '#0f172a' }}>{profile?.nim || '-'}</div>
          </div>
          <div style={{ background: '#f8fafc', padding: '0.75rem', borderRadius: '8px', border: '1px solid #e2e8f0' }}>
            <div style={{ fontSize: '0.72rem', color: '#64748b' }}>Email Terdaftar</div>
            <div style={{ fontWeight: 700, color: '#0f172a' }}>{profile?.email || '-'}</div>
          </div>
          <div style={{ background: '#f8fafc', padding: '0.75rem', borderRadius: '8px', border: '1px solid #e2e8f0' }}>
            <div style={{ fontSize: '0.72rem', color: '#64748b' }}>Peran (Role)</div>
            <div style={{ fontWeight: 700, color: '#0f172a' }}>{profile?.role || '-'}</div>
          </div>
          <div style={{ background: '#f8fafc', padding: '0.75rem', borderRadius: '8px', border: '1px solid #e2e8f0' }}>
            <div style={{ fontSize: '0.72rem', color: '#64748b', display: 'flex', alignItems: 'center', gap: '4px' }}>
              <Smartphone size={12} /> Device ID Binding
            </div>
            <div style={{ fontWeight: 700, fontFamily: 'monospace', color: profile?.deviceId ? '#047857' : '#94a3b8' }}>
              {profile?.deviceId || 'Belum Terikat'}
            </div>
          </div>

          {profile?.role === 'Penghuni' && (
            <>
              <div style={{ background: '#f8fafc', padding: '0.75rem', borderRadius: '8px', border: '1px solid #e2e8f0' }}>
                <div style={{ fontSize: '0.72rem', color: '#64748b', display: 'flex', alignItems: 'center', gap: '4px' }}>
                  <Building size={12} /> Gedung &amp; Kamar
                </div>
                <div style={{ fontWeight: 700, color: '#0f172a' }}>
                  {profile?.namaGedung ? `${profile.namaGedung} — ${profile.noKamar || '-'} (${profile.lorong || '-'})` : 'Belum dialokasikan'}
                </div>
              </div>
              <div style={{ background: '#f8fafc', padding: '0.75rem', borderRadius: '8px', border: '1px solid #e2e8f0' }}>
                <div style={{ fontSize: '0.72rem', color: '#64748b' }}>Fasilitator Pembina</div>
                <div style={{ fontWeight: 700, color: '#0f172a' }}>{profile?.fasilNama || 'Belum dialokasikan'}</div>
              </div>
            </>
          )}

          {profile?.role === 'Fasil' && (
            <div style={{ background: '#f8fafc', padding: '0.75rem', borderRadius: '8px', border: '1px solid #e2e8f0', gridColumn: '1 / -1' }}>
              <div style={{ fontSize: '0.72rem', color: '#64748b', display: 'flex', alignItems: 'center', gap: '4px' }}>
                <Building size={12} /> Wilayah Binaan Aktif
              </div>
              <div style={{ fontWeight: 700, color: '#0f172a' }}>
                {wilayahBinaan?.label || profile?.lorongBinaan || 'Belum dialokasikan'}
              </div>
            </div>
          )}
        </div>
      </div>

      <div className="grid-2">
        {/* Form Edit Informasi Pribadi (Field Diizinkan Saja) */}
        <div className="card">
          <h3 style={{ fontSize: '1rem', fontWeight: 700, marginTop: 0, marginBottom: '0.5rem', display: 'flex', alignItems: 'center', gap: '0.5rem' }}>
            <UserIcon size={18} color="#047857" /> Perbarui Informasi Pribadi
          </h3>
          <p style={{ fontSize: '0.78rem', color: '#64748b', marginTop: 0, marginBottom: '1rem' }}>
            Anda hanya dapat mengubah Nama Lengkap, Asal Daerah, dan Jenis Kelamin pada akun Anda sendiri.
          </p>

          {profileMsg.text && (
            <div style={{
              marginBottom: '1rem',
              padding: '0.7rem 0.9rem',
              borderRadius: '8px',
              fontSize: '0.82rem',
              background: profileMsg.type === 'success' ? '#ecfdf5' : '#fef2f2',
              color: profileMsg.type === 'success' ? '#065f46' : '#991b1b',
              border: `1px solid ${profileMsg.type === 'success' ? '#a7f3d0' : '#fecaca'}`,
              display: 'flex',
              alignItems: 'center',
              gap: '0.5rem'
            }}>
              {profileMsg.type === 'success' ? <CheckCircle2 size={16} /> : <AlertCircle size={16} />}
              <span>{profileMsg.text}</span>
            </div>
          )}

          <form onSubmit={handleUpdateProfile}>
            <div style={{ marginBottom: '1rem' }}>
              <label style={{ display: 'block', fontSize: '0.82rem', fontWeight: 600, marginBottom: '0.3rem' }}>Nama Lengkap</label>
              <input
                type="text"
                value={nama}
                onChange={(e) => setNama(e.target.value)}
                required
                maxLength={100}
                style={{ width: '100%', padding: '0.6rem', borderRadius: '8px', border: '1px solid #cbd5e1', boxSizing: 'border-box' }}
              />
            </div>

            <div style={{ marginBottom: '1rem' }}>
              <label style={{ display: 'block', fontSize: '0.82rem', fontWeight: 600, marginBottom: '0.3rem' }}>Asal Daerah</label>
              <input
                type="text"
                value={asal}
                onChange={(e) => setAsal(e.target.value)}
                maxLength={100}
                placeholder="Contoh: Padang / Bukittinggi"
                style={{ width: '100%', padding: '0.6rem', borderRadius: '8px', border: '1px solid #cbd5e1', boxSizing: 'border-box' }}
              />
            </div>

            <div style={{ marginBottom: '1.25rem' }}>
              <label style={{ display: 'block', fontSize: '0.82rem', fontWeight: 600, marginBottom: '0.3rem' }}>Jenis Kelamin</label>
              <select
                value={jenisKelamin}
                onChange={(e) => setJenisKelamin(e.target.value)}
                style={{ width: '100%', padding: '0.6rem', borderRadius: '8px', border: '1px solid #cbd5e1' }}
              >
                <option value="L">Laki-laki (L)</option>
                <option value="P">Perempuan (P)</option>
              </select>
            </div>

            <button
              type="submit"
              disabled={savingProfile}
              className="btn btn-primary"
              style={{ background: '#047857', padding: '0.65rem 1.25rem', fontWeight: 700 }}
            >
              {savingProfile ? 'Menyimpan...' : 'Simpan Perubahan Profil'}
            </button>
          </form>
        </div>

        {/* Form Ubah Kata Sandi */}
        <div className="card">
          <h3 style={{ fontSize: '1rem', fontWeight: 700, marginTop: 0, marginBottom: '0.5rem', display: 'flex', alignItems: 'center', gap: '0.5rem' }}>
            <Lock size={18} color="#2563eb" /> Ubah Kata Sandi
          </h3>
          <p style={{ fontSize: '0.78rem', color: '#64748b', marginTop: 0, marginBottom: '1rem' }}>
            Demi keamanan, mengubah kata sandi akan mencabut seluruh sesi JWT lama dan meminta Anda login kembali.
          </p>

          {passwordMsg.text && (
            <div style={{
              marginBottom: '1rem',
              padding: '0.7rem 0.9rem',
              borderRadius: '8px',
              fontSize: '0.82rem',
              background: passwordMsg.type === 'success' ? '#ecfdf5' : '#fef2f2',
              color: passwordMsg.type === 'success' ? '#065f46' : '#991b1b',
              border: `1px solid ${passwordMsg.type === 'success' ? '#a7f3d0' : '#fecaca'}`,
              display: 'flex',
              alignItems: 'center',
              gap: '0.5rem'
            }}>
              {passwordMsg.type === 'success' ? <CheckCircle2 size={16} /> : <AlertCircle size={16} />}
              <span>{passwordMsg.text}</span>
            </div>
          )}

          <form onSubmit={handleChangePassword}>
            <div style={{ marginBottom: '1rem' }}>
              <label style={{ display: 'block', fontSize: '0.82rem', fontWeight: 600, marginBottom: '0.3rem' }}>Kata Sandi Lama</label>
              <input
                type="password"
                value={oldPassword}
                onChange={(e) => setOldPassword(e.target.value)}
                required
                style={{ width: '100%', padding: '0.6rem', borderRadius: '8px', border: '1px solid #cbd5e1', boxSizing: 'border-box' }}
              />
            </div>

            <div style={{ marginBottom: '1rem' }}>
              <label style={{ display: 'block', fontSize: '0.82rem', fontWeight: 600, marginBottom: '0.3rem' }}>Kata Sandi Baru (Min. 6 Karakter)</label>
              <input
                type="password"
                value={newPassword}
                onChange={(e) => setNewPassword(e.target.value)}
                required
                minLength={6}
                style={{ width: '100%', padding: '0.6rem', borderRadius: '8px', border: '1px solid #cbd5e1', boxSizing: 'border-box' }}
              />
            </div>

            <div style={{ marginBottom: '1.25rem' }}>
              <label style={{ display: 'block', fontSize: '0.82rem', fontWeight: 600, marginBottom: '0.3rem' }}>Konfirmasi Kata Sandi Baru</label>
              <input
                type="password"
                value={confirmPassword}
                onChange={(e) => setConfirmPassword(e.target.value)}
                required
                minLength={6}
                style={{ width: '100%', padding: '0.6rem', borderRadius: '8px', border: '1px solid #cbd5e1', boxSizing: 'border-box' }}
              />
            </div>

            <button
              type="submit"
              disabled={savingPassword}
              className="btn btn-primary"
              style={{ background: '#2563eb', padding: '0.65rem 1.25rem', fontWeight: 700 }}
            >
              {savingPassword ? 'Memproses...' : 'Perbarui Kata Sandi'}
            </button>
          </form>
        </div>
      </div>
    </div>
  );
};

export default ProfilePage;
