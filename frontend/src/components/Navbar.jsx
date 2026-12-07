import React, { useState } from 'react';
import { useNavigate } from 'react-router-dom';
import { useAuth } from '../contexts/AuthContext';
import { LogOut, User as UserIcon, Menu, X } from 'lucide-react';

const Navbar = ({ onMenuClick }) => {
  const { user, logoutUser } = useAuth();
  const navigate = useNavigate();
  const [showLogoutConfirm, setShowLogoutConfirm] = useState(false);
  const [loggingOut, setLoggingOut] = useState(false);

  const handleConfirmLogout = async () => {
    setLoggingOut(true);
    try {
      await logoutUser();
      setShowLogoutConfirm(false);
      navigate('/login', { replace: true });
    } finally {
      setLoggingOut(false);
    }
  };

  return (
    <>
      <header className="header">
        <div style={{ display: 'flex', alignItems: 'center', gap: '1rem' }}>
          <button
            className="btn"
            style={{ padding: '0.5rem', backgroundColor: 'transparent', border: 'none' }}
            onClick={onMenuClick}
          >
            <Menu size={24} color="#1e293b" />
          </button>
          <h2 style={{ fontSize: '1.1rem', color: '#1e293b', margin: 0 }}>
            Sistem Absensi Asrama UNAND
          </h2>
        </div>
        {user && (
          <div className="user-profile">
            <button
              type="button"
              onClick={() => navigate('/profile')}
              title="Buka Halaman Profil"
              style={{
                display: 'flex',
                alignItems: 'center',
                gap: '0.6rem',
                background: 'transparent',
                border: 'none',
                cursor: 'pointer',
                textAlign: 'right',
                padding: '0.2rem 0.4rem',
                borderRadius: '8px'
              }}
            >
              <div>
                <div style={{ fontWeight: 600, fontSize: '0.9rem', color: '#0f172a' }}>{user.nama}</div>
                <div style={{ fontSize: '0.8rem', color: '#64748b' }}>
                  {user.nim ? `NIM: ${user.nim}` : user.email}
                </div>
              </div>
              <UserIcon size={18} color="#475569" />
            </button>
            <span className={`badge-role role-${user.role}`}>{user.role}</span>
            <button
              type="button"
              onClick={() => setShowLogoutConfirm(true)}
              className="btn btn-danger"
              style={{ padding: '0.4rem 0.75rem', fontSize: '0.8rem' }}
            >
              <LogOut size={14} /> Logout
            </button>
          </div>
        )}
      </header>

      {/* Dialog Konfirmasi Logout */}
      {showLogoutConfirm && (
        <div style={{
          position: 'fixed',
          top: 0,
          left: 0,
          right: 0,
          bottom: 0,
          backgroundColor: 'rgba(15, 23, 42, 0.72)',
          backdropFilter: 'blur(3px)',
          zIndex: 1300,
          display: 'flex',
          alignItems: 'center',
          justifyContent: 'center',
          padding: '1rem'
        }}>
          <div style={{ background: '#fff', borderRadius: '16px', maxWidth: '420px', width: '100%', overflow: 'hidden', boxShadow: '0 20px 25px -5px rgba(0,0,0,0.2)' }}>
            <div style={{ background: '#0f172a', color: '#fff', padding: '1rem 1.4rem', display: 'flex', justifyContent: 'space-between', alignItems: 'center' }}>
              <h3 style={{ margin: 0, fontSize: '1rem', fontWeight: 700, display: 'flex', alignItems: 'center', gap: '0.5rem' }}>
                <LogOut size={18} color="#f87171" /> Konfirmasi Logout
              </h3>
              <button
                type="button"
                onClick={() => setShowLogoutConfirm(false)}
                disabled={loggingOut}
                style={{ background: 'transparent', border: 'none', color: '#fff', cursor: 'pointer' }}
              >
                <X size={18} />
              </button>
            </div>
            <div style={{ padding: '1.4rem' }}>
              <p style={{ margin: '0 0 0.5rem', fontSize: '0.92rem', fontWeight: 600, color: '#0f172a' }}>
                Apakah Anda yakin ingin logout?
              </p>
              <p style={{ margin: '0 0 1.4rem', fontSize: '0.8rem', color: '#64748b' }}>
                Sesi login Anda akan diakhiri dan token autentikasi yang aktif akan dicabut.
              </p>
              <div style={{ display: 'flex', justifyContent: 'flex-end', gap: '0.65rem' }}>
                <button
                  type="button"
                  onClick={() => setShowLogoutConfirm(false)}
                  disabled={loggingOut}
                  className="btn btn-secondary"
                >
                  Batal
                </button>
                <button
                  type="button"
                  onClick={handleConfirmLogout}
                  disabled={loggingOut}
                  className="btn btn-danger"
                  style={{ fontWeight: 700 }}
                >
                  {loggingOut ? 'Mengakhiri Sesi...' : 'Ya, Logout'}
                </button>
              </div>
            </div>
          </div>
        </div>
      )}
    </>
  );
};

export default Navbar;
