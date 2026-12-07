import React, { createContext, useContext, useState } from 'react';
import { authService } from '../services/api';

const AuthContext = createContext();

export const AuthProvider = ({ children }) => {
  const [user, setUser] = useState(() => {
    const saved = localStorage.getItem('asrama_user');
    return saved ? JSON.parse(saved) : null;
  });

  const loginUser = (userData) => {
    setUser(userData);
    localStorage.setItem('asrama_user', JSON.stringify(userData));
  };

  const updateUserProfileState = (updatedProfile) => {
    setUser((prev) => {
      if (!prev) return prev;
      const merged = {
        ...prev,
        nama: updatedProfile.nama ?? prev.nama,
        asal: updatedProfile.asal ?? prev.asal,
        jenisKelamin: updatedProfile.jenisKelamin ?? prev.jenisKelamin,
      };
      localStorage.setItem('asrama_user', JSON.stringify(merged));
      return merged;
    });
  };

  const logoutUser = async () => {
    try {
      await authService.logout();
    } finally {
      setUser(null);
      localStorage.removeItem('asrama_user');
    }
  };

  return (
    <AuthContext.Provider value={{ user, loginUser, updateUserProfileState, logoutUser }}>
      {children}
    </AuthContext.Provider>
  );
};

export const useAuth = () => useContext(AuthContext);
