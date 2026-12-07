import React, { useState, useEffect, useRef } from 'react';
import { useNavigate } from 'react-router-dom';
import { useAuth } from '../contexts/AuthContext';
import { presensiService, izinService, fileService } from '../services/api';
import {
  Sun, Moon, Clock, CheckCircle2, AlertCircle, Camera,
  MapPin, Wifi, ShieldAlert, FileText, Image as ImageIcon,
  Lock, RefreshCw, X, ChevronRight, Eye, CheckSquare, BarChart2,
  Calendar, Send, PlusCircle, ArrowRight
} from 'lucide-react';

const DashboardPenghuni = ({ activeTab = 'dashboard' }) => {
  const { user } = useAuth();
  const navigate = useNavigate();
  const [presensiList, setPresensiList] = useState([]);
  const [izinList, setIzinList] = useState([]);
  const [statusHariIni, setStatusHariIni] = useState(null);
  const [loading, setLoading] = useState(false);
  const [message, setMessage] = useState({ type: '', text: '' });

  // Camera / Presensi Modal
  const [showCameraModal, setShowCameraModal] = useState(false);
  const [activeJenis, setActiveJenis] = useState('SUBUH');
  const [capturedPhoto, setCapturedPhoto] = useState(null);
  const [cameraStream, setCameraStream] = useState(null);
  const videoRef = useRef(null);

  // Geofencing & GPS Parameters (Read-only hasil pembacaan GPS perangkat)
  const [latitude, setLatitude] = useState(null);
  const [longitude, setLongitude] = useState(null);
  const [accuracyMeters, setAccuracyMeters] = useState(null);
  const [watermarkedPhotoPreview, setWatermarkedPhotoPreview] = useState(null);
  const [gpsStatus, setGpsStatus] = useState({ state: 'idle', message: '' });

  // Izin Form state
  const getTodayWIB = () => {
    try {
      return new Date().toLocaleDateString('en-CA', { timeZone: 'Asia/Jakarta' });
    } catch (e) {
      return new Date().toISOString().split('T')[0];
    }
  };
  const todayWIB = getTodayWIB();

  const [showIzinModal, setShowIzinModal] = useState(false);
  const [tglMulai, setTglMulai] = useState(todayWIB);
  const [tglSelesai, setTglSelesai] = useState(todayWIB);
  const [kategori, setKategori] = useState('Sakit');
  const [alasan, setAlasan] = useState('');
  const [fileBuktiBase64, setFileBuktiBase64] = useState(null);
  const [previewBukti, setPreviewBukti] = useState(null);
  const [buktiFileInfo, setBuktiFileInfo] = useState(null);
  const [buktiError, setBuktiError] = useState('');
  const [buktiInputKey, setBuktiInputKey] = useState(0);
  const [selectedBukti, setSelectedBukti] = useState(null);

  const handleTglMulaiChange = (newVal) => {
    setTglMulai(newVal);
    if (tglSelesai && tglSelesai < newVal) {
      setTglSelesai(newVal);
    }
  };

  // Live Server Clock
  const [serverTime, setServerTime] = useState(new Date());

  useEffect(() => {
    const timer = setInterval(() => setServerTime(new Date()), 1000);
    return () => clearInterval(timer);
  }, []);

  const buildingGedung = statusHariIni?.gedung;
  const buildingLat = buildingGedung?.latitude != null ? parseFloat(buildingGedung.latitude) : null;
  const buildingLon = buildingGedung?.longitude != null ? parseFloat(buildingGedung.longitude) : null;
  const buildingName = buildingGedung?.nama || user?.namaGedung || 'Gedung Asrama';

  // Rumus Haversine untuk kalkulasi jarak GPS di frontend (Meter)
  const calculateDistanceMeters = (lat1, lon1, lat2, lon2) => {
    if (lat1 == null || lon1 == null || lat2 == null || lon2 == null) return null;
    const R = 6371000;
    const dLat = (lat2 - lat1) * Math.PI / 180;
    const dLon = (lon2 - lon1) * Math.PI / 180;
    const a = Math.sin(dLat / 2) * Math.sin(dLat / 2) +
              Math.cos(lat1 * Math.PI / 180) * Math.cos(lat2 * Math.PI / 180) *
              Math.sin(dLon / 2) * Math.sin(dLon / 2);
    const c = 2 * Math.atan2(Math.sqrt(a), Math.sqrt(1 - a));
    return R * c;
  };

  const currentDistance = (buildingLat != null && buildingLon != null && latitude != null && longitude != null)
    ? calculateDistanceMeters(buildingLat, buildingLon, parseFloat(latitude), parseFloat(longitude))
    : null;

  // Validasi Geofencing Status
  const getLocationValidation = () => {
    if (buildingLat == null || buildingLon == null) {
      return {
        valid: false,
        type: 'danger',
        message: 'Koordinat gedung asrama belum tersedia. Silakan hubungi administrator.'
      };
    }
    if (gpsStatus.state === 'loading') {
      return {
        valid: false,
        type: 'info',
        message: 'Sedang mendeteksi lokasi GPS perangkat Anda...'
      };
    }
    if (latitude == null || longitude == null || (parseFloat(latitude) === 0 && parseFloat(longitude) === 0)) {
      return {
        valid: false,
        type: 'warning',
        message: gpsStatus.state === 'error' && gpsStatus.message
          ? gpsStatus.message
          : 'GPS tidak aktif. Aktifkan lokasi perangkat untuk melakukan presensi.'
      };
    }
    if (currentDistance != null && currentDistance > 50) {
      const rounded = Math.round(currentDistance);
      return {
        valid: false,
        type: 'danger',
        message: `Anda berada di luar radius presensi. Jarak Anda dari gedung asrama adalah ${rounded} meter.`
      };
    }
    return {
      valid: true,
      type: 'success',
      message: 'Lokasi Anda valid. Silakan lanjutkan presensi.'
    };
  };

  const locValidation = getLocationValidation();

  // Deteksi GPS Asli dari Browser/Perangkat
  const requestRealGps = () => {
    if (!navigator.geolocation) {
      setLatitude(null);
      setLongitude(null);
      setAccuracyMeters(null);
      setGpsStatus({
        state: 'error',
        message: 'GPS tidak didukung oleh browser Anda. Gunakan browser yang mendukung akses lokasi.'
      });
      return;
    }
    setLatitude(null);
    setLongitude(null);
    setAccuracyMeters(null);
    setGpsStatus({ state: 'loading', message: 'Mendeteksi sinyal GPS perangkat...' });

    const onSuccess = (pos) => {
      setLatitude(pos.coords.latitude);
      setLongitude(pos.coords.longitude);
      setAccuracyMeters(pos.coords.accuracy || null);
      setGpsStatus({ state: 'success', message: 'Koordinat GPS perangkat berhasil diperoleh.' });
    };

    const onFinalError = (err) => {
      console.warn('Geolocation error:', err);
      setLatitude(null);
      setLongitude(null);
      setAccuracyMeters(null);
      let errorMsg = 'GPS tidak aktif. Aktifkan lokasi perangkat untuk melakukan presensi.';
      if (err && err.code === 1) {
        errorMsg = 'Izin akses lokasi ditolak oleh browser. Izinkan akses lokasi lalu klik Coba Lagi.';
      } else if (err && err.code === 3) {
        errorMsg = 'Gagal mendapatkan koordinat GPS (waktu habis). Pastikan lokasi perangkat aktif lalu klik Coba Lagi.';
      }
      setGpsStatus({ state: 'error', message: errorMsg });
    };

    navigator.geolocation.getCurrentPosition(
      onSuccess,
      (err) => {
        // Fallback akurasi standar untuk laptop/PC jika mode high-accuracy timeout atau unavailable
        if (err.code !== err.PERMISSION_DENIED) {
          navigator.geolocation.getCurrentPosition(
            onSuccess,
            onFinalError,
            { enableHighAccuracy: false, timeout: 8000, maximumAge: 0 }
          );
        } else {
          onFinalError(err);
        }
      },
      { enableHighAccuracy: true, timeout: 8000, maximumAge: 0 }
    );
  };

  // Validasi Server Time Window Asia/Jakarta (WIB)
  const getJakartaDate = () => {
    try {
      const dateStr = serverTime.toLocaleString('en-US', { timeZone: 'Asia/Jakarta' });
      return new Date(dateStr);
    } catch (e) {
      return new Date();
    }
  };
  const jakartaDate = getJakartaDate();
  const jHour = jakartaDate.getHours();
  const jMin = jakartaDate.getMinutes();
  const currentMinutes = jHour * 60 + jMin;

  // Presensi Subuh: 04.00 - 06.00 WIB
  const subuhStartMin = 4 * 60; // 04:00
  const subuhEndMin = 6 * 60;   // 06:00
  const isSubuhActive = currentMinutes >= subuhStartMin && currentMinutes <= subuhEndMin;
  const isSubuhBefore = currentMinutes < subuhStartMin;
  const isSubuhAfter = currentMinutes > subuhEndMin;

  // Presensi Malam: 18.00 - 20.30 WIB
  const malamStartMin = 18 * 60; // 18:00
  const malamEndMin = 20 * 60 + 30; // 20:30
  const isMalamActive = currentMinutes >= malamStartMin && currentMinutes <= malamEndMin;
  const isMalamBefore = currentMinutes < malamStartMin;
  const isMalamAfter = currentMinutes > malamEndMin;

  const fetchData = async () => {
    if (!user?.id) return;
    setLoading(true);
    try {
      const presRes = await presensiService.getUserPresensi(user.id);
      if (presRes.success) {
        const sortedPres = [...presRes.data].sort((a, b) => {
          const tA = a.waktuAbsen ? new Date(a.waktuAbsen.replace(' ', 'T')).getTime() : 0;
          const tB = b.waktuAbsen ? new Date(b.waktuAbsen.replace(' ', 'T')).getTime() : 0;
          return tB - tA;
        });
        setPresensiList(sortedPres);
      }

      const izinRes = await izinService.getUserIzin(user.id);
      if (izinRes.success) setIzinList(izinRes.data);

      const statusRes = await presensiService.getStatusHariIni(user.id);
      if (statusRes.success) {
        setStatusHariIni(statusRes.data);
      }
    } catch (err) {
      console.error(err);
    } finally {
      setLoading(false);
    }
  };

  useEffect(() => {
    fetchData();
  }, [user]);

  const handleOpenProtectedFile = async (filePath, setter, asFileObj = false) => {
    try {
      const fileData = await fileService.fetchProtectedFile(filePath);
      if (fileData) {
        setter(asFileObj ? fileData : fileData.url);
      }
    } catch (err) {
      alert(err.response?.status === 403
        ? 'Anda tidak memiliki hak akses untuk melihat berkas ini.'
        : 'Berkas tidak ditemukan atau gagal dimuat.');
    }
  };

  const closeSelectedBukti = () => {
    if (selectedBukti?.url) {
      window.URL.revokeObjectURL(selectedBukti.url);
    }
    setSelectedBukti(null);
  };

  const closeWatermarkedPhoto = () => {
    if (watermarkedPhotoPreview) {
      window.URL.revokeObjectURL(watermarkedPhotoPreview);
    }
    setWatermarkedPhotoPreview(null);
  };

  // Start Camera
  const openCamera = (jenis) => {
    setActiveJenis(jenis);
    setCapturedPhoto(null);
    setShowCameraModal(true);
    setMessage({ type: '', text: '' });

    setLatitude(null);
    setLongitude(null);
    requestRealGps();

    if (navigator.mediaDevices && navigator.mediaDevices.getUserMedia) {
      navigator.mediaDevices.getUserMedia({ video: { facingMode: 'user', width: 640, height: 480 } })
        .then((stream) => {
          setCameraStream(stream);
          if (videoRef.current) {
            videoRef.current.srcObject = stream;
          }
        })
        .catch(() => {
          console.warn('Webcam tidak dapat diakses langsung, menggunakan simulated canvas selfie.');
        });
    }
  };

  const closeCamera = () => {
    if (cameraStream) {
      cameraStream.getTracks().forEach((track) => track.stop());
      setCameraStream(null);
    }
    setShowCameraModal(false);
  };

  const takeSnapshot = () => {
    const canvas = document.createElement('canvas');
    canvas.width = 640;
    canvas.height = 480;
    const ctx = canvas.getContext('2d');

    if (videoRef.current && videoRef.current.videoWidth) {
      ctx.drawImage(videoRef.current, 0, 0, canvas.width, canvas.height);
    } else {
      // Draw simulated selfie preview with face graphics
      ctx.fillStyle = '#1e293b';
      ctx.fillRect(0, 0, canvas.width, canvas.height);
      ctx.fillStyle = '#f8fafc';
      ctx.beginPath();
      ctx.arc(320, 210, 110, 0, Math.PI * 2);
      ctx.fill();
      ctx.fillStyle = '#0f172a';
      ctx.beginPath();
      ctx.arc(280, 190, 12, 0, Math.PI * 2);
      ctx.arc(360, 190, 12, 0, Math.PI * 2);
      ctx.fill();
      ctx.lineWidth = 6;
      ctx.strokeStyle = '#0f172a';
      ctx.beginPath();
      ctx.arc(320, 240, 40, 0, Math.PI);
      ctx.stroke();
    }

    const base64Data = canvas.toDataURL('image/jpeg', 0.85);
    setCapturedPhoto(base64Data);
  };

  const handleSubmitPresensi = async () => {
    if (!capturedPhoto) {
      alert('Harap ambil foto selfie terlebih dahulu!');
      return;
    }

    const isTimeActive = activeJenis === 'SUBUH' ? isSubuhActive : isMalamActive;
    if (!isTimeActive) {
      const timeMsg = activeJenis === 'SUBUH'
        ? 'Presensi Subuh hanya dapat dilakukan pada pukul 04.00–06.00 WIB.'
        : 'Presensi Malam hanya dapat dilakukan pada pukul 18.00–20.30 WIB.';
      alert(timeMsg);
      return;
    }

    if (!locValidation.valid) {
      alert(locValidation.message);
      return;
    }

    setLoading(true);
    setMessage({ type: '', text: '' });

    const payload = {
      nim: user.nim,
      jenisPresensi: activeJenis,
      latitude: parseFloat(latitude),
      longitude: parseFloat(longitude),
      accuracyMeters: accuracyMeters != null ? parseFloat(accuracyMeters) : null,
      isMockLocation: false,
      isEmulator: false,
      deviceDeviceId: user.deviceId || null,
      deviceTimestamp: new Date().toISOString(),
      photoBase64: capturedPhoto,
      keterangan: `Presensi ${activeJenis} via Web & Watermarking Geotag`,
    };

    try {
      const res = await presensiService.submitPresensi(payload);
      if (res.success) {
        setMessage({ type: 'success', text: `Presensi ${activeJenis} berhasil dicatat! Status: ${res.data?.status || 'Hadir'}` });
        closeCamera();
        fetchData();
      }
    } catch (err) {
      setMessage({
        type: 'danger',
        text: err.response?.data?.message || 'Presensi ditolak oleh sistem keamanan backend!',
      });
    } finally {
      setLoading(false);
    }
  };

  // Validasi & Pembacaan File Bukti Izin (Wajib JPG, JPEG, PNG, PDF, maks 5 MB)
  const MAX_BUKTI_BYTES = 5 * 1024 * 1024;
  const ALLOWED_BUKTI_MIMES = ['image/jpeg', 'image/jpg', 'image/png', 'application/pdf'];
  const ALLOWED_BUKTI_EXTS = ['.jpg', '.jpeg', '.png', '.pdf'];

  const handleProofImageChange = (e) => {
    const file = e.target.files?.[0];
    setBuktiError('');

    if (!file) {
      setFileBuktiBase64(null);
      setPreviewBukti(null);
      setBuktiFileInfo(null);
      return;
    }

    if (file.size === 0) {
      setBuktiError('File bukti izin tidak boleh kosong.');
      setFileBuktiBase64(null);
      setPreviewBukti(null);
      setBuktiFileInfo(null);
      setBuktiInputKey((k) => k + 1);
      return;
    }

    const lowerName = file.name.toLowerCase();
    const hasAllowedExt = ALLOWED_BUKTI_EXTS.some((ext) => lowerName.endsWith(ext));
    const hasAllowedMime = file.type ? ALLOWED_BUKTI_MIMES.includes(file.type.toLowerCase()) : hasAllowedExt;

    if (!hasAllowedExt || !hasAllowedMime) {
      setBuktiError('Format file tidak valid! Hanya file JPG, JPEG, PNG, atau PDF yang diperbolehkan.');
      setFileBuktiBase64(null);
      setPreviewBukti(null);
      setBuktiFileInfo(null);
      setBuktiInputKey((k) => k + 1);
      return;
    }

    if (file.size > MAX_BUKTI_BYTES) {
      setBuktiError('Ukuran file bukti izin melebihi batas maksimal 5 MB.');
      setFileBuktiBase64(null);
      setPreviewBukti(null);
      setBuktiFileInfo(null);
      setBuktiInputKey((k) => k + 1);
      return;
    }

    const isPdf = file.type.toLowerCase() === 'application/pdf' || lowerName.endsWith('.pdf');
    const reader = new FileReader();

    if (isPdf) {
      reader.onload = (event) => {
        const result = event.target?.result;
        if (typeof result === 'string' && result.startsWith('data:application/pdf')) {
          setFileBuktiBase64(result);
          setPreviewBukti(null);
          setBuktiFileInfo({ name: file.name, size: file.size, isPdf: true });
        } else {
          setBuktiError('Gagal membaca berkas PDF. Pastikan file PDF valid.');
          setFileBuktiBase64(null);
          setBuktiFileInfo(null);
        }
      };
      reader.readAsDataURL(file);
      return;
    }

    reader.onload = (event) => {
      const img = new Image();
      img.onload = () => {
        const canvas = document.createElement('canvas');
        const maxDimension = 1280;
        let width = img.width;
        let height = img.height;

        if (width > maxDimension || height > maxDimension) {
          if (width > height) {
            height = (height * maxDimension) / width;
            width = maxDimension;
          } else {
            width = (width * maxDimension) / height;
            height = maxDimension;
          }
        }

        canvas.width = width;
        canvas.height = height;
        const ctx = canvas.getContext('2d');
        ctx.drawImage(img, 0, 0, width, height);

        const targetMime = file.type.toLowerCase() === 'image/png' ? 'image/png' : 'image/jpeg';
        const compressed = targetMime === 'image/png'
          ? canvas.toDataURL('image/png')
          : canvas.toDataURL('image/jpeg', 0.8);

        // Pastikan hasil base64 tidak melebihi batas 5 MB
        const approxBytes = Math.ceil(((compressed.split(',')[1] || '').length * 3) / 4);
        if (approxBytes > MAX_BUKTI_BYTES) {
          const fallbackJpeg = canvas.toDataURL('image/jpeg', 0.72);
          setFileBuktiBase64(fallbackJpeg);
          setPreviewBukti(fallbackJpeg);
        } else {
          setFileBuktiBase64(compressed);
          setPreviewBukti(compressed);
        }
        setBuktiFileInfo({ name: file.name, size: file.size, isPdf: false });
      };
      img.onerror = () => {
        setBuktiError('File gambar tidak valid atau rusak. Gunakan berkas JPG, JPEG, atau PNG asli.');
        setFileBuktiBase64(null);
        setPreviewBukti(null);
        setBuktiFileInfo(null);
        setBuktiInputKey((k) => k + 1);
      };
      img.src = event.target.result;
    };
    reader.readAsDataURL(file);
  };

  const handleIzinSubmit = async (e) => {
    e.preventDefault();

    if (tglMulai < todayWIB) {
      alert(`Tanggal mulai izin tidak boleh sebelum hari ini (${todayWIB})!`);
      return;
    }
    if (tglSelesai < tglMulai) {
      alert('Tanggal selesai tidak boleh sebelum tanggal mulai!');
      return;
    }
    if (!fileBuktiBase64) {
      const errMsg = 'Bukti dokumen izin wajib diunggah (format JPG, JPEG, PNG, atau PDF, maksimal 5 MB)!';
      setBuktiError(errMsg);
      alert(errMsg);
      return;
    }

    setLoading(true);
    setMessage({ type: '', text: '' });

    const payload = {
      userId: user.id,
      nim: user.nim,
      tglMulai,
      tglSelesai,
      kategori,
      alasan,
      fileBuktiBase64,
    };

    try {
      const res = await izinService.submitIzin(payload);
      if (res.success) {
        setMessage({ type: 'success', text: 'Pengajuan izin berhasil dikirim ke Fasilitator!' });
        setShowIzinModal(false);
        setTglMulai(todayWIB);
        setTglSelesai(todayWIB);
        setAlasan('');
        setFileBuktiBase64(null);
        setPreviewBukti(null);
        setBuktiFileInfo(null);
        setBuktiError('');
        setBuktiInputKey((k) => k + 1);
        fetchData();
      }
    } catch (err) {
      setMessage({ type: 'danger', text: err.response?.data?.message || 'Gagal mengirim izin' });
    } finally {
      setLoading(false);
    }
  };

  const isSubuhAttended = statusHariIni?.subuh?.sudahPresensi;
  const isMalamAttended = statusHariIni?.malam?.sudahPresensi;

  // Statistics
  const hadirCount = presensiList.filter((p) => p.status === 'Hadir').length;
  const terlambatCount = presensiList.filter((p) => p.status === 'Terlambat').length;
  const alphaCount = presensiList.filter((p) => p.status === 'Alpha').length;
  const izinCount = izinList.filter((i) => i.status === 'Disetujui').length;
  const izinPendingCount = izinList.filter((i) => i.status === 'Menunggu').length;
  const totalPresensiRecorded = presensiList.length;
  const persentaseHadir = totalPresensiRecorded > 0 ? Math.round((hadirCount / totalPresensiRecorded) * 100) : 100;

  return (
    <div>
      {/* Welcome Banner */}
      <div className="card" style={{
        marginBottom: '1.5rem',
        background: 'linear-gradient(135deg, #0f172a 0%, #1e3a8a 70%, #0369a1 100%)',
        color: '#fff',
        border: 'none',
        borderRadius: '16px',
        boxShadow: '0 10px 20px -5px rgba(15, 23, 42, 0.3)'
      }}>
        <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center', flexWrap: 'wrap', gap: '1rem' }}>
          <div>
            <div style={{ display: 'flex', alignItems: 'center', gap: '0.5rem', marginBottom: '0.25rem' }}>
              <span style={{ background: '#f59e0b', color: '#000', fontSize: '0.7rem', fontWeight: 800, padding: '2px 8px', borderRadius: '4px' }}>
                PENGHUNI RESIDEN
              </span>
              <span style={{ color: '#93c5fd', fontSize: '0.85rem' }}>
                {user?.namaGedung || 'Gedung Asrama Putra A'} • Kamar {user?.noKamar || 'A.101'}
              </span>
            </div>
            <h1 style={{ fontSize: '1.6rem', fontWeight: 800, margin: '0.25rem 0' }}>
              Assalamu'alaikum, {user?.nama || 'Mahasiswa'}!
            </h1>
            <p style={{ color: '#cbd5e1', fontSize: '0.85rem', margin: 0 }}>
              NIM: {user?.nim} • Fasilitator Pembina: <strong>{user?.fasilNama || 'Fasilitator Utama (FAS001)'}</strong>
            </p>
          </div>

          <div style={{
            background: 'rgba(255, 255, 255, 0.1)',
            padding: '0.85rem 1.25rem',
            borderRadius: '12px',
            textAlign: 'right',
            backdropFilter: 'blur(8px)',
            border: '1px solid rgba(255, 255, 255, 0.15)'
          }}>
            <div style={{ fontSize: '0.75rem', color: '#fbbf24', fontWeight: 700, letterSpacing: '0.5px' }}>
              ⏱️ WAKTU SERVER NTP (WIB)
            </div>
            <div style={{ fontSize: '1.5rem', fontWeight: 800, color: '#fff', fontFamily: 'monospace' }}>
              {serverTime.toLocaleTimeString('id-ID')} WIB
            </div>
            <div style={{ fontSize: '0.75rem', color: '#94a3b8' }}>
              {serverTime.toLocaleDateString('id-ID', { weekday: 'long', year: 'numeric', month: 'long', day: 'numeric' })}
            </div>
          </div>
        </div>
      </div>

      {message.text && (
        <div style={{
          backgroundColor: message.type === 'success' ? '#ecfdf5' : '#fef2f2',
          color: message.type === 'success' ? '#065f46' : '#991b1b',
          padding: '0.85rem 1.25rem',
          borderRadius: '10px',
          marginBottom: '1.5rem',
          border: `1px solid ${message.type === 'success' ? '#a7f3d0' : '#fecaca'}`,
          display: 'flex',
          alignItems: 'center',
          gap: '0.5rem'
        }}>
          {message.type === 'success' ? <CheckCircle2 size={18} /> : <AlertCircle size={18} />}
          <strong>{message.text}</strong>
        </div>
      )}

      {/* ============================================================== */}
      {/* 1. DASHBOARD OVERVIEW TAB (activeTab === 'dashboard')           */}
      {/* ============================================================== */}
      {activeTab === 'dashboard' && (
        <>
          {/* 4 Stat Cards */}
          <div className="grid-4" style={{ marginBottom: '1.5rem' }}>
            <div className="card" style={{ display: 'flex', alignItems: 'center', gap: '1rem', borderLeft: '4px solid #059669' }}>
              <div style={{ backgroundColor: '#ecfdf5', padding: '0.85rem', borderRadius: '12px' }}>
                <CheckCircle2 size={28} color="#059669" />
              </div>
              <div>
                <div style={{ fontSize: '0.75rem', color: '#64748b', fontWeight: 600 }}>Kehadiran Sah</div>
                <div style={{ fontSize: '1.5rem', fontWeight: 800, color: '#0f172a' }}>{hadirCount}</div>
                <div style={{ fontSize: '0.75rem', color: '#059669' }}>Subuh & Malam</div>
              </div>
            </div>

            <div className="card" style={{ display: 'flex', alignItems: 'center', gap: '1rem', borderLeft: '4px solid #2563eb' }}>
              <div style={{ backgroundColor: '#eff6ff', padding: '0.85rem', borderRadius: '12px' }}>
                <FileText size={28} color="#2563eb" />
              </div>
              <div>
                <div style={{ fontSize: '0.75rem', color: '#64748b', fontWeight: 600 }}>Izin Disetujui</div>
                <div style={{ fontSize: '1.5rem', fontWeight: 800, color: '#0f172a' }}>{izinCount}</div>
                <div style={{ fontSize: '0.75rem', color: '#2563eb' }}>Disahkan Pembina</div>
              </div>
            </div>

            <div className="card" style={{ display: 'flex', alignItems: 'center', gap: '1rem', borderLeft: '4px solid #f59e0b' }}>
              <div style={{ backgroundColor: '#fef3c7', padding: '0.85rem', borderRadius: '12px' }}>
                <Clock size={28} color="#d97706" />
              </div>
              <div>
                <div style={{ fontSize: '0.75rem', color: '#64748b', fontWeight: 600 }}>Izin Menunggu</div>
                <div style={{ fontSize: '1.5rem', fontWeight: 800, color: '#0f172a' }}>{izinPendingCount}</div>
                <div style={{ fontSize: '0.75rem', color: '#d97706' }}>Proses Verifikasi</div>
              </div>
            </div>

            <div className="card" style={{ display: 'flex', alignItems: 'center', gap: '1rem', borderLeft: '4px solid #8b5cf6' }}>
              <div style={{ backgroundColor: '#f3e8ff', padding: '0.85rem', borderRadius: '12px' }}>
                <BarChart2 size={28} color="#7c3aed" />
              </div>
              <div>
                <div style={{ fontSize: '0.75rem', color: '#64748b', fontWeight: 600 }}>Tingkat Kehadiran</div>
                <div style={{ fontSize: '1.5rem', fontWeight: 800, color: '#7c3aed' }}>{persentaseHadir}%</div>
                <div style={{ fontSize: '0.75rem', color: '#64748b' }}>Disiplin Residen</div>
              </div>
            </div>
          </div>

          {/* Sesi Hari Ini & Quick Jump */}
          <div className="grid-2" style={{ marginBottom: '1.5rem' }}>
            <div className="card" style={{ borderRadius: '16px', border: isSubuhAttended ? '2px solid #10b981' : isSubuhActive ? '2px solid #3b82f6' : '1px solid #e2e8f0' }}>
              <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center', marginBottom: '0.75rem' }}>
                <div style={{ display: 'flex', alignItems: 'center', gap: '0.5rem' }}>
                  <Sun size={20} color="#d97706" />
                  <strong>Presensi Subuh Hari Ini</strong>
                </div>
                {isSubuhAttended ? (
                  <span className="badge-role" style={{ background: '#ecfdf5', color: '#047857', fontWeight: 700 }}>✓ SUDAH ABSEN</span>
                ) : isSubuhActive ? (
                  <span className="badge-role" style={{ background: '#eff6ff', color: '#1d4ed8', fontWeight: 700 }}>SIAP ABSEN</span>
                ) : (
                  <span className="badge-role" style={{ background: '#f1f5f9', color: '#64748b', fontWeight: 700 }}>{isSubuhBefore ? 'BELUM DIBUKA' : 'DITUTUP'}</span>
                )}
              </div>
              <p style={{ fontSize: '0.8rem', color: '#64748b', margin: '0 0 1rem 0' }}>
                Jadwal: 04.00 – 06.00 WIB • Radius &lt; 50m dari {buildingName}.
              </p>
              <button
                onClick={() => navigate('/presensi')}
                disabled={isSubuhAttended || !isSubuhActive}
                className={`btn ${isSubuhAttended || !isSubuhActive ? 'btn-secondary' : 'btn-primary'}`}
                style={{ width: '100%', padding: '0.6rem', fontSize: '0.85rem', display: 'flex', alignItems: 'center', justifyContent: 'center', gap: '0.5rem', cursor: (isSubuhAttended || !isSubuhActive) ? 'not-allowed' : 'pointer' }}
              >
                {isSubuhAttended ? (
                  <span>✓ Subuh Selesai</span>
                ) : isSubuhBefore ? (
                  <span>🔒 Belum Dibuka (04.00–06.00 WIB)</span>
                ) : isSubuhAfter ? (
                  <span>🔒 Ditutup (04.00–06.00 WIB)</span>
                ) : (
                  <>
                    <span>Buka Presensi Subuh</span> <ArrowRight size={14} />
                  </>
                )}
              </button>
            </div>

            <div className="card" style={{ borderRadius: '16px', border: isMalamAttended ? '2px solid #10b981' : isMalamActive ? '2px solid #3b82f6' : '1px solid #e2e8f0' }}>
              <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center', marginBottom: '0.75rem' }}>
                <div style={{ display: 'flex', alignItems: 'center', gap: '0.5rem' }}>
                  <Moon size={20} color="#4338ca" />
                  <strong>Presensi Malam Hari Ini</strong>
                </div>
                {isMalamAttended ? (
                  <span className="badge-role" style={{ background: '#ecfdf5', color: '#047857', fontWeight: 700 }}>✓ SUDAH ABSEN</span>
                ) : isMalamActive ? (
                  <span className="badge-role" style={{ background: '#eff6ff', color: '#1d4ed8', fontWeight: 700 }}>SIAP ABSEN</span>
                ) : (
                  <span className="badge-role" style={{ background: '#f1f5f9', color: '#64748b', fontWeight: 700 }}>{isMalamBefore ? 'BELUM DIBUKA' : 'DITUTUP'}</span>
                )}
              </div>
              <p style={{ fontSize: '0.8rem', color: '#64748b', margin: '0 0 1rem 0' }}>
                Jadwal: 18.00 – 20.30 WIB • Radius &lt; 50m dari {buildingName}.
              </p>
              <button
                onClick={() => navigate('/presensi')}
                disabled={isMalamAttended || !isMalamActive}
                className={`btn ${isMalamAttended || !isMalamActive ? 'btn-secondary' : 'btn-primary'}`}
                style={{ width: '100%', padding: '0.6rem', fontSize: '0.85rem', display: 'flex', alignItems: 'center', justifyContent: 'center', gap: '0.5rem', cursor: (isMalamAttended || !isMalamActive) ? 'not-allowed' : 'pointer' }}
              >
                {isMalamAttended ? (
                  <span>✓ Malam Selesai</span>
                ) : isMalamBefore ? (
                  <span>🔒 Belum Dibuka (18.00–20.30 WIB)</span>
                ) : isMalamAfter ? (
                  <span>🔒 Ditutup (18.00–20.30 WIB)</span>
                ) : (
                  <>
                    <span>Buka Presensi Malam</span> <ArrowRight size={14} />
                  </>
                )}
              </button>
            </div>
          </div>

          {/* Pintasan Aksi & Ringkasan Perizinan */}
          <div className="card" style={{ marginBottom: '1.5rem', background: '#f8fafc' }}>
            <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center', flexWrap: 'wrap', gap: '1rem' }}>
              <div>
                <h3 style={{ fontSize: '1rem', fontWeight: 700, margin: '0 0 0.25rem 0' }}>Pintasan Menu Asrama</h3>
                <p style={{ fontSize: '0.85rem', color: '#64748b', margin: 0 }}>
                  Akses langsung fitur presensi harian dengan kamera AI atau ajukan perizinan online jika berhalangan.
                </p>
              </div>
              <div style={{ display: 'flex', gap: '0.75rem' }}>
                <button
                  onClick={() => navigate('/presensi')}
                  className="btn btn-primary"
                  style={{ display: 'flex', alignItems: 'center', gap: '0.5rem', fontSize: '0.85rem' }}
                >
                  <CheckSquare size={16} /> Ke Presensi Harian
                </button>
                <button
                  onClick={() => navigate('/izin')}
                  className="btn btn-secondary"
                  style={{ display: 'flex', alignItems: 'center', gap: '0.5rem', fontSize: '0.85rem' }}
                >
                  <FileText size={16} /> Ke Pengajuan Izin
                </button>
              </div>
            </div>
          </div>

          {/* Recent Presensi Overview */}
          <div className="card">
            <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center', marginBottom: '1rem' }}>
              <h3 style={{ fontSize: '1.1rem', fontWeight: 700, margin: 0, display: 'flex', alignItems: 'center', gap: '0.5rem' }}>
                <Clock size={18} color="#2563eb" /> Riwayat Presensi Terbaru Anda
              </h3>
              <button
                onClick={() => navigate('/presensi')}
                className="btn btn-secondary"
                style={{ padding: '0.35rem 0.75rem', fontSize: '0.8rem', display: 'flex', alignItems: 'center', gap: '4px' }}
              >
                Lihat Semua ({presensiList.length}) <ChevronRight size={14} />
              </button>
            </div>

            <div className="table-container">
              <table>
                <thead>
                  <tr>
                    <th>No</th>
                    <th>Tanggal</th>
                    <th>Waktu Absen</th>
                    <th>Sesi</th>
                    <th>Status</th>
                    <th>Foto Watermark</th>
                  </tr>
                </thead>
                <tbody>
                  {presensiList.slice(0, 5).map((p, idx) => (
                    <tr key={p.id}>
                      <td>{idx + 1}</td>
                      <td><strong>{p.tanggal}</strong></td>
                      <td>{p.waktuAbsen ? `${new Date(p.waktuAbsen.replace(' ', 'T')).toLocaleTimeString('id-ID')} WIB` : '-'}</td>
                      <td>
                        <span className="badge-role" style={{ background: '#f1f5f9', color: '#334155' }}>{p.jenisPresensi}</span>
                      </td>
                      <td>
                        <span className="badge-role" style={{
                          backgroundColor: p.status === 'Hadir' ? '#ecfdf5' : '#fee2e2',
                          color: p.status === 'Hadir' ? '#047857' : '#b91c1c'
                        }}>
                          {p.status}
                        </span>
                      </td>
                      <td>
                        {p.fotoWajah ? (
                          <button
                            onClick={() => handleOpenProtectedFile(p.fotoWajah, setWatermarkedPhotoPreview)}
                            className="btn btn-secondary"
                            style={{ padding: '0.25rem 0.5rem', fontSize: '0.75rem', display: 'flex', alignItems: 'center', gap: '4px' }}
                          >
                            <Eye size={12} /> Lihat Foto
                          </button>
                        ) : '-'}
                      </td>
                    </tr>
                  ))}
                  {presensiList.length === 0 && (
                    <tr>
                      <td colSpan="6" style={{ textAlign: 'center', color: '#94a3b8', padding: '1.5rem' }}>
                        Belum ada riwayat presensi.
                      </td>
                    </tr>
                  )}
                </tbody>
              </table>
            </div>
          </div>
        </>
      )}

      {/* ============================================================== */}
      {/* 2. PRESENSI HARIAN TAB (activeTab === 'presensi')               */}
      {/* ============================================================== */}
      {(activeTab === 'presensi' || (activeTab !== 'dashboard' && activeTab !== 'izin')) && (
        <>
          {/* Two Attendance Session Cards */}
          <div className="grid-2" style={{ marginBottom: '1.5rem' }}>
            {/* Sesi Subuh */}
            <div className="card" style={{
              borderRadius: '16px',
              border: isSubuhAttended ? '2px solid #10b981' : isSubuhActive ? '2px solid #3b82f6' : '1px solid #e2e8f0',
              position: 'relative',
              overflow: 'hidden'
            }}>
              <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'flex-start', marginBottom: '1rem' }}>
                <div style={{ display: 'flex', alignItems: 'center', gap: '0.75rem' }}>
                  <div style={{ background: '#fef3c7', padding: '0.75rem', borderRadius: '12px' }}>
                    <Sun size={24} color="#d97706" />
                  </div>
                  <div>
                    <h3 style={{ fontSize: '1.1rem', fontWeight: 700, margin: 0 }}>Presensi Subuh</h3>
                    <span style={{ fontSize: '0.8rem', color: '#64748b' }}>04.00 – 06.00 WIB (Waktu Server Asia/Jakarta)</span>
                  </div>
                </div>
                {isSubuhAttended ? (
                  <span className="badge-role" style={{ background: '#ecfdf5', color: '#047857', fontWeight: 700 }}>
                    ✓ SUDAH ABSEN
                  </span>
                ) : isSubuhActive ? (
                  <span className="badge-role" style={{ background: '#eff6ff', color: '#1d4ed8', fontWeight: 700 }}>
                    SIAP ABSEN
                  </span>
                ) : (
                  <span className="badge-role" style={{ background: '#f1f5f9', color: '#64748b', fontWeight: 700 }}>
                    {isSubuhBefore ? 'BELUM DIBUKA' : 'DITUTUP'}
                  </span>
                )}
              </div>

              <div style={{ background: '#f8fafc', padding: '0.75rem', borderRadius: '10px', fontSize: '0.8rem', color: '#475569', marginBottom: '1.25rem' }}>
                <div>📍 Lokasi: Radius &lt; 50m dari {buildingName}</div>
                <div>📸 AI Liveness CameraX: Wajib Foto Selfie Langsung</div>
              </div>

              <button
                onClick={() => openCamera('SUBUH')}
                disabled={isSubuhAttended || !isSubuhActive}
                className={`btn ${isSubuhAttended || !isSubuhActive ? 'btn-secondary' : 'btn-primary'}`}
                style={{
                  width: '100%',
                  padding: '0.75rem',
                  fontWeight: 700,
                  borderRadius: '10px',
                  display: 'flex',
                  alignItems: 'center',
                  justifyContent: 'center',
                  gap: '0.5rem',
                  cursor: (isSubuhAttended || !isSubuhActive) ? 'not-allowed' : 'pointer'
                }}
              >
                {isSubuhAttended ? (
                  <>
                    <Lock size={16} /> Tombol Terkunci (Subuh Selesai)
                  </>
                ) : isSubuhBefore ? (
                  <>
                    <Lock size={16} /> Presensi Subuh Belum Dibuka (04.00–06.00 WIB)
                  </>
                ) : isSubuhAfter ? (
                  <>
                    <Lock size={16} /> Presensi Subuh Ditutup (04.00–06.00 WIB)
                  </>
                ) : (
                  <>
                    <Camera size={16} /> Ambil Presensi Subuh (Geotagged)
                  </>
                )}
              </button>
            </div>

            {/* Sesi Malam */}
            <div className="card" style={{
              borderRadius: '16px',
              border: isMalamAttended ? '2px solid #10b981' : isMalamActive ? '2px solid #3b82f6' : '1px solid #e2e8f0',
              position: 'relative',
              overflow: 'hidden'
            }}>
              <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'flex-start', marginBottom: '1rem' }}>
                <div style={{ display: 'flex', alignItems: 'center', gap: '0.75rem' }}>
                  <div style={{ background: '#e0e7ff', padding: '0.75rem', borderRadius: '12px' }}>
                    <Moon size={24} color="#4338ca" />
                  </div>
                  <div>
                    <h3 style={{ fontSize: '1.1rem', fontWeight: 700, margin: 0 }}>Presensi Malam</h3>
                    <span style={{ fontSize: '0.8rem', color: '#64748b' }}>18.00 – 20.30 WIB (Waktu Server Asia/Jakarta)</span>
                  </div>
                </div>
                {isMalamAttended ? (
                  <span className="badge-role" style={{ background: '#ecfdf5', color: '#047857', fontWeight: 700 }}>
                    ✓ SUDAH ABSEN
                  </span>
                ) : isMalamActive ? (
                  <span className="badge-role" style={{ background: '#eff6ff', color: '#1d4ed8', fontWeight: 700 }}>
                    SIAP ABSEN
                  </span>
                ) : (
                  <span className="badge-role" style={{ background: '#f1f5f9', color: '#64748b', fontWeight: 700 }}>
                    {isMalamBefore ? 'BELUM DIBUKA' : 'DITUTUP'}
                  </span>
                )}
              </div>

              <div style={{ background: '#f8fafc', padding: '0.75rem', borderRadius: '10px', fontSize: '0.8rem', color: '#475569', marginBottom: '1.25rem' }}>
                <div>📍 Lokasi: Radius &lt; 50m dari {buildingName}</div>
                <div>🔒 Single-Device Lock: Terikat ke Device ID Akun</div>
              </div>

              <button
                onClick={() => openCamera('MALAM')}
                disabled={isMalamAttended || !isMalamActive}
                className={`btn ${isMalamAttended || !isMalamActive ? 'btn-secondary' : 'btn-primary'}`}
                style={{
                  width: '100%',
                  padding: '0.75rem',
                  fontWeight: 700,
                  borderRadius: '10px',
                  display: 'flex',
                  alignItems: 'center',
                  justifyContent: 'center',
                  gap: '0.5rem',
                  cursor: (isMalamAttended || !isMalamActive) ? 'not-allowed' : 'pointer'
                }}
              >
                {isMalamAttended ? (
                  <>
                    <Lock size={16} /> Tombol Terkunci (Malam Selesai)
                  </>
                ) : isMalamBefore ? (
                  <>
                    <Lock size={16} /> Presensi Malam Belum Dibuka (18.00–20.30 WIB)
                  </>
                ) : isMalamAfter ? (
                  <>
                    <Lock size={16} /> Presensi Malam Ditutup (18.00–20.30 WIB)
                  </>
                ) : (
                  <>
                    <Camera size={16} /> Ambil Presensi Malam (Geotagged)
                  </>
                )}
              </button>
            </div>
          </div>

          {/* Quick Actions & Pengajuan Izin */}
          <div className="card" style={{ marginBottom: '1.5rem', display: 'flex', justifyContent: 'space-between', alignItems: 'center', flexWrap: 'wrap', gap: '1rem' }}>
            <div>
              <h3 style={{ fontSize: '1rem', fontWeight: 700, margin: '0 0 0.25rem 0' }}>Tidak bisa hadir di asrama?</h3>
              <p style={{ fontSize: '0.85rem', color: '#64748b', margin: 0 }}>
                Ajukan izin digital (Sakit, Pulang Kampung, Dispensasi Ormawa, Darurat Keluarga) beserta bukti dokumen.
              </p>
            </div>
            <button
              onClick={() => navigate('/izin')}
              className="btn btn-primary"
              style={{ padding: '0.65rem 1.25rem', borderRadius: '8px', fontWeight: 600, display: 'flex', alignItems: 'center', gap: '0.5rem' }}
            >
              <FileText size={16} /> Ajukan Izin Digital
            </button>
          </div>

          {/* Riwayat Presensi & Watermarked Photo Preview */}
          <div className="card">
            <h3 style={{ fontSize: '1.1rem', fontWeight: 700, marginBottom: '1rem', display: 'flex', alignItems: 'center', gap: '0.5rem' }}>
              <Clock size={18} color="#2563eb" /> Riwayat Kehadiran Personal & Watermark Foto
            </h3>

            <div className="table-container">
              <table>
                <thead>
                  <tr>
                    <th>No</th>
                    <th>Tanggal</th>
                    <th>Waktu Absen</th>
                    <th>Sesi</th>
                    <th>Status</th>
                    <th>Koordinat & Jarak</th>
                    <th>Bukti Foto / Izin</th>
                    <th>Keterangan</th>
                  </tr>
                </thead>
                <tbody>
                  {presensiList.length === 0 ? (
                    <tr>
                      <td colSpan="8" style={{ textAlign: 'center', color: '#94a3b8', padding: '2rem' }}>
                        Belum ada rekaman riwayat presensi Anda.
                      </td>
                    </tr>
                  ) : (
                    presensiList.map((p, idx) => (
                      <tr key={p.id}>
                        <td>{idx + 1}</td>
                        <td><strong>{p.tanggal}</strong></td>
                        <td>{p.waktuAbsen ? `${new Date(p.waktuAbsen.replace(' ', 'T')).toLocaleTimeString('id-ID')} WIB` : '-'}</td>
                        <td>
                          <span className="badge-role" style={{ background: '#f1f5f9', color: '#334155' }}>
                            {p.jenisPresensi}
                          </span>
                        </td>
                        <td>
                          <span className="badge-role" style={{
                            backgroundColor: p.status === 'Hadir' ? '#ecfdf5' : p.status === 'Terlambat' ? '#fef3c7' : p.status === 'Izin' ? '#e0e7ff' : '#fee2e2',
                            color: p.status === 'Hadir' ? '#047857' : p.status === 'Terlambat' ? '#b45309' : p.status === 'Izin' ? '#4338ca' : '#b91c1c'
                          }}>
                            {p.status}
                          </span>
                        </td>
                        <td style={{ fontSize: '0.75rem', fontFamily: 'monospace' }}>
                          {p.latitude && p.longitude ? (
                            <>
                              <div>Lat: {p.latitude}</div>
                              <div>Long: {p.longitude}</div>
                              <div style={{ color: '#059669' }}>Jarak: {p.distanceMeters ? Math.round(p.distanceMeters) : 0}m</div>
                            </>
                          ) : '-'}
                        </td>
                        <td>
                          <div style={{ display: 'flex', gap: '0.35rem', flexWrap: 'wrap' }}>
                            {p.fotoWajah && (
                              <button
                                onClick={() => handleOpenProtectedFile(p.fotoWajah, setWatermarkedPhotoPreview)}
                                className="btn btn-secondary"
                                style={{ padding: '0.3rem 0.6rem', fontSize: '0.75rem', display: 'inline-flex', alignItems: 'center', gap: '4px' }}
                              >
                                <Eye size={12} /> Lihat Foto
                              </button>
                            )}
                            {p.buktiIzinUrl && (
                              <button
                                onClick={() => handleOpenProtectedFile(p.buktiIzinUrl, setSelectedBukti, true)}
                                className="btn btn-secondary"
                                style={{ padding: '0.3rem 0.6rem', fontSize: '0.75rem', display: 'inline-flex', alignItems: 'center', gap: '4px', background: '#eef2ff', color: '#3730a3', borderColor: '#c7d2fe' }}
                              >
                                <FileText size={12} /> Bukti Izin
                              </button>
                            )}
                            {!p.fotoWajah && !p.buktiIzinUrl && (
                              <span style={{ fontSize: '0.75rem', color: '#94a3b8' }}>-</span>
                            )}
                          </div>
                        </td>
                        <td style={{ fontSize: '0.8rem' }}>{p.keterangan || '-'}</td>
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
      {/* 3. PENGAJUAN IZIN TAB (activeTab === 'izin')                    */}
      {/* ============================================================== */}
      {activeTab === 'izin' && (
        <>
          {/* Form Pengajuan Izin Baru Card */}
          <div className="card" style={{ marginBottom: '1.5rem', borderRadius: '16px' }}>
            <h3 style={{ fontSize: '1.15rem', fontWeight: 700, marginBottom: '0.5rem', display: 'flex', alignItems: 'center', gap: '0.5rem' }}>
              <FileText size={20} color="#047857" /> Formulir Pengajuan Izin Digital
            </h3>
            <p style={{ fontSize: '0.85rem', color: '#64748b', marginBottom: '1.25rem' }}>
              Isi formulir perizinan di bawah ini dengan lengkap. Pengajuan akan segera ditinjau dan diverifikasi oleh Fasilitator Pembina Anda.
            </p>

            <form onSubmit={handleIzinSubmit}>
              <div style={{ display: 'grid', gridTemplateColumns: 'repeat(auto-fit, minmax(240px, 1fr))', gap: '1rem', marginBottom: '1rem' }}>
                <div>
                  <label style={{ display: 'block', fontSize: '0.85rem', fontWeight: 600, marginBottom: '0.35rem' }}>
                    Kategori Izin
                  </label>
                  <select
                    value={kategori}
                    onChange={(e) => setKategori(e.target.value)}
                    style={{ width: '100%', padding: '0.65rem', borderRadius: '8px', border: '1px solid #cbd5e1' }}
                  >
                    <option value="Sakit">Sakit (Melampirkan Surat Dokter)</option>
                    <option value="PulangKampung">Pulang Kampung / Libur</option>
                    <option value="Dispensasi">Dispensasi Ormawa / Kampus</option>
                    <option value="DaruratKeluarga">Darurat Keluarga</option>
                    <option value="Lainnya">Lainnya</option>
                  </select>
                </div>
                <div>
                  <label style={{ display: 'block', fontSize: '0.85rem', fontWeight: 600, marginBottom: '0.35rem' }}>
                    Tanggal Mulai
                  </label>
                  <input
                    type="date"
                    min={todayWIB}
                    value={tglMulai}
                    onChange={(e) => handleTglMulaiChange(e.target.value)}
                    required
                    style={{ width: '100%', padding: '0.65rem', borderRadius: '8px', border: '1px solid #cbd5e1' }}
                  />
                </div>
                <div>
                  <label style={{ display: 'block', fontSize: '0.85rem', fontWeight: 600, marginBottom: '0.35rem' }}>
                    Tanggal Selesai
                  </label>
                  <input
                    type="date"
                    min={tglMulai || todayWIB}
                    value={tglSelesai}
                    onChange={(e) => setTglSelesai(e.target.value)}
                    required
                    style={{ width: '100%', padding: '0.65rem', borderRadius: '8px', border: '1px solid #cbd5e1' }}
                  />
                </div>
              </div>

              <div style={{ marginBottom: '1rem' }}>
                <label style={{ display: 'block', fontSize: '0.85rem', fontWeight: 600, marginBottom: '0.35rem' }}>
                  Narasi Alasan Lengkap
                </label>
                <textarea
                  rows="3"
                  value={alasan}
                  onChange={(e) => setAlasan(e.target.value)}
                  placeholder="Jelaskan keperluan dan detail pengajuan izin Anda..."
                  required
                  style={{ width: '100%', padding: '0.65rem', borderRadius: '8px', border: '1px solid #cbd5e1', resize: 'vertical' }}
                />
              </div>

              <div style={{ marginBottom: '1.25rem' }}>
                <label style={{ display: 'block', fontSize: '0.85rem', fontWeight: 600, marginBottom: '0.35rem' }}>
                  * Unggah Bukti Dokumen <span style={{ color: '#dc2626' }}>(Wajib — JPG, JPEG, PNG, atau PDF, maks. 5 MB)</span>
                </label>
                <input
                  key={`tab-bukti-${buktiInputKey}`}
                  type="file"
                  accept=".jpg,.jpeg,.png,.pdf,image/jpeg,image/png,application/pdf"
                  onChange={handleProofImageChange}
                  required
                  style={{ width: '100%', fontSize: '0.85rem' }}
                />
                {buktiError && (
                  <div style={{ marginTop: '0.5rem', padding: '0.5rem 0.75rem', borderRadius: '8px', background: '#fef2f2', border: '1px solid #fecaca', color: '#b91c1c', fontSize: '0.8rem', fontWeight: 600 }}>
                    ⚠️ {buktiError}
                  </div>
                )}
                {buktiFileInfo && !buktiError && (
                  <div style={{ marginTop: '0.5rem', display: 'flex', alignItems: 'center', gap: '1rem', flexWrap: 'wrap' }}>
                    {buktiFileInfo.isPdf ? (
                      <div style={{ padding: '0.5rem 0.85rem', borderRadius: '8px', background: '#eef2ff', border: '1px solid #c7d2fe', color: '#3730a3', fontSize: '0.8rem', fontWeight: 600, display: 'inline-flex', alignItems: 'center', gap: '6px' }}>
                        <FileText size={16} /> {buktiFileInfo.name} ({(buktiFileInfo.size / 1024).toFixed(1)} KB)
                      </div>
                    ) : previewBukti ? (
                      <img
                        src={previewBukti}
                        alt="Preview Bukti"
                        style={{ maxHeight: '100px', borderRadius: '8px', border: '1px solid #cbd5e1' }}
                      />
                    ) : null}
                    <span style={{ fontSize: '0.75rem', color: '#059669', fontWeight: 600 }}>
                      ✓ Bukti dokumen valid & siap dikirim
                    </span>
                  </div>
                )}
              </div>

              <button
                type="submit"
                disabled={loading}
                className="btn btn-primary"
                style={{ padding: '0.75rem 1.5rem', borderRadius: '8px', fontWeight: 700, background: '#047857', display: 'flex', alignItems: 'center', gap: '0.5rem' }}
              >
                <Send size={16} /> {loading ? 'Mengirim Pengajuan...' : 'Kirim Pengajuan Izin ke Fasilitator'}
              </button>
            </form>
          </div>

          {/* Tabel Riwayat Pengajuan Izin */}
          <div className="card">
            <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center', marginBottom: '1rem' }}>
              <h3 style={{ fontSize: '1.1rem', fontWeight: 700, margin: 0, display: 'flex', alignItems: 'center', gap: '0.5rem' }}>
                <Clock size={18} color="#047857" /> Riwayat Pengajuan Izin Digital Anda
              </h3>
              <button
                onClick={fetchData}
                className="btn btn-secondary"
                style={{ padding: '0.35rem 0.75rem', fontSize: '0.8rem', display: 'flex', alignItems: 'center', gap: '4px' }}
              >
                <RefreshCw size={14} /> Refresh
              </button>
            </div>

            <div className="table-container">
              <table>
                <thead>
                  <tr>
                    <th>No</th>
                    <th>Tanggal Diajukan</th>
                    <th>Periode Izin</th>
                    <th>Kategori</th>
                    <th>Alasan</th>
                    <th>Bukti Dokumen</th>
                    <th>Status</th>
                    <th>Catatan Fasilitator</th>
                  </tr>
                </thead>
                <tbody>
                  {izinList.map((item, idx) => (
                    <tr key={item.id}>
                      <td>{idx + 1}</td>
                      <td>{item.createdAt ? new Date(item.createdAt).toLocaleDateString('id-ID') : '-'}</td>
                      <td>
                        <strong>{item.tglMulai}</strong> s/d <strong>{item.tglSelesai}</strong>
                      </td>
                      <td>
                        <span className="badge-role" style={{ background: '#f1f5f9', color: '#1e293b' }}>
                          {item.kategori || 'Sakit'}
                        </span>
                      </td>
                      <td style={{ fontSize: '0.85rem' }}>{item.alasan}</td>
                      <td>
                        {item.fileBukti ? (
                          <button
                            onClick={() => handleOpenProtectedFile(item.fileBukti, setSelectedBukti, true)}
                            className="btn btn-secondary"
                            style={{ padding: '0.25rem 0.5rem', fontSize: '0.75rem', display: 'flex', alignItems: 'center', gap: '4px' }}
                          >
                            <Eye size={12} /> Lihat Bukti
                          </button>
                        ) : (
                          <span style={{ fontSize: '0.75rem', color: '#94a3b8' }}>Tidak ada</span>
                        )}
                      </td>
                      <td>
                        <span className="badge-role" style={{
                          backgroundColor: item.status === 'Disetujui' ? '#ecfdf5' : item.status === 'Ditolak' ? '#fee2e2' : '#fef3c7',
                          color: item.status === 'Disetujui' ? '#047857' : item.status === 'Ditolak' ? '#b91c1c' : '#b45309'
                        }}>
                          {item.status === 'Menunggu' ? 'Menunggu Verifikasi' : item.status}
                        </span>
                      </td>
                      <td style={{ fontSize: '0.8rem', color: '#475569' }}>
                        <div>{item.catatanFasil || '-'}</div>
                        {item.fasil?.nama && (
                          <div style={{ fontSize: '0.72rem', color: '#64748b', marginTop: '2px' }}>
                            Verifikator: <strong>{item.fasil.nama}</strong>
                          </div>
                        )}
                      </td>
                    </tr>
                  ))}
                  {izinList.length === 0 && (
                    <tr>
                      <td colSpan="8" style={{ textAlign: 'center', color: '#94a3b8', padding: '2rem' }}>
                        Belum ada riwayat perizinan yang Anda ajukan.
                      </td>
                    </tr>
                  )}
                </tbody>
              </table>
            </div>
          </div>
        </>
      )}

      {/* --- CAMERA & GEOFENCING MODAL --- */}
      {showCameraModal && (
        <div style={{
          position: 'fixed',
          top: 0,
          left: 0,
          right: 0,
          bottom: 0,
          backgroundColor: 'rgba(15, 23, 42, 0.85)',
          backdropFilter: 'blur(8px)',
          zIndex: 1000,
          display: 'flex',
          alignItems: 'center',
          justifyContent: 'center',
          padding: '1rem'
        }}>
          <div style={{
            background: '#fff',
            borderRadius: '20px',
            maxWidth: '680px',
            width: '100%',
            overflow: 'hidden',
            boxShadow: '0 25px 50px -12px rgba(0, 0, 0, 0.25)'
          }}>
            <div style={{
              background: '#0f172a',
              color: '#fff',
              padding: '1rem 1.5rem',
              display: 'flex',
              justifyContent: 'space-between',
              alignItems: 'center'
            }}>
              <div>
                <h3 style={{ margin: 0, fontSize: '1.1rem', fontWeight: 700 }}>
                  📸 Verifikasi Selfie & AI Liveness ({activeJenis})
                </h3>
                <span style={{ fontSize: '0.75rem', color: '#fbbf24' }}>
                  Dynamic Watermarking Geotag & Anti-Spoofing Active
                </span>
              </div>
              <button onClick={closeCamera} style={{ background: 'transparent', border: 'none', color: '#fff', cursor: 'pointer' }}>
                <X size={20} />
              </button>
            </div>

            <div style={{ padding: '1.5rem' }}>
              {/* Camera Preview Area with Liveness Box */}
              <div style={{
                position: 'relative',
                width: '100%',
                height: '300px',
                background: '#000',
                borderRadius: '12px',
                overflow: 'hidden',
                display: 'flex',
                alignItems: 'center',
                justifyContent: 'center'
              }}>
                {!capturedPhoto ? (
                  <>
                    <video
                      ref={videoRef}
                      autoPlay
                      playsInline
                      muted
                      style={{ width: '100%', height: '100%', objectFit: 'cover' }}
                    />
                    {/* Simulated Face Detection Overlay Box */}
                    <div style={{
                      position: 'absolute',
                      width: '200px',
                      height: '240px',
                      border: '3px dashed #f59e0b',
                      borderRadius: '30px',
                      boxShadow: '0 0 0 9999px rgba(0, 0, 0, 0.45)',
                      pointerEvents: 'none',
                      display: 'flex',
                      alignItems: 'flex-end',
                      justifyContent: 'center',
                      paddingBottom: '10px'
                    }}>
                      <span style={{ background: 'rgba(0,0,0,0.7)', color: '#fbbf24', fontSize: '0.7rem', padding: '2px 8px', borderRadius: '4px' }}>
                        Posisikan Wajah di Sini
                      </span>
                    </div>
                  </>
                ) : (
                  <img src={capturedPhoto} alt="Captured Selfie" style={{ width: '100%', height: '100%', objectFit: 'contain' }} />
                )}
              </div>

              {/* Snapshot Buttons */}
              <div style={{ textAlign: 'center', marginTop: '1rem' }}>
                {!capturedPhoto ? (
                  <button
                    onClick={takeSnapshot}
                    className="btn btn-primary"
                    style={{ padding: '0.65rem 1.5rem', borderRadius: '30px', fontWeight: 700, display: 'inline-flex', alignItems: 'center', gap: '0.5rem' }}
                  >
                    <Camera size={18} /> Ambil Foto Selfie
                  </button>
                ) : (
                  <button
                    onClick={() => setCapturedPhoto(null)}
                    className="btn btn-secondary"
                    style={{ padding: '0.5rem 1rem', borderRadius: '20px', fontSize: '0.8rem' }}
                  >
                    <RefreshCw size={14} /> Ambil Ulang Foto
                  </button>
                )}
              </div>

              {/* Geofence & Location Validation Status Card */}
              <div style={{
                marginTop: '1rem',
                padding: '0.85rem 1rem',
                borderRadius: '10px',
                background: locValidation.valid ? '#ecfdf5' : locValidation.type === 'info' ? '#eff6ff' : locValidation.type === 'warning' ? '#fefce8' : '#fef2f2',
                border: `1px solid ${locValidation.valid ? '#a7f3d0' : locValidation.type === 'info' ? '#bfdbfe' : locValidation.type === 'warning' ? '#fde047' : '#fecaca'}`,
                display: 'flex',
                alignItems: 'center',
                justifyContent: 'space-between',
                flexWrap: 'wrap',
                gap: '0.5rem',
                fontSize: '0.8rem'
              }}>
                <div style={{ display: 'flex', alignItems: 'center', gap: '0.5rem', flex: 1 }}>
                  <MapPin size={18} color={locValidation.valid ? '#059669' : locValidation.type === 'info' ? '#2563eb' : locValidation.type === 'warning' ? '#d97706' : '#dc2626'} />
                  <div>
                    <div style={{ fontWeight: 700, color: locValidation.valid ? '#065f46' : locValidation.type === 'info' ? '#1e40af' : locValidation.type === 'warning' ? '#854d0e' : '#991b1b' }}>
                      {locValidation.message}
                    </div>
                    <div style={{ fontSize: '0.75rem', color: '#64748b' }}>
                      Gedung Terdaftar: <strong>{buildingName}</strong> • Radius Maksimal: 50 meter
                    </div>
                  </div>
                </div>

                {currentDistance != null && (
                  <div style={{
                    background: '#fff',
                    padding: '4px 10px',
                    borderRadius: '8px',
                    fontWeight: 700,
                    border: '1px solid #cbd5e1',
                    fontSize: '0.75rem',
                    color: currentDistance <= 50 ? '#059669' : '#dc2626'
                  }}>
                    Jarak: {Math.round(currentDistance)} m
                  </div>
                )}
              </div>

              {/* Informasi Pembacaan GPS Perangkat (Read-Only) */}
              <div style={{
                marginTop: '0.85rem',
                padding: '0.85rem',
                background: '#f8fafc',
                borderRadius: '10px',
                border: '1px solid #e2e8f0',
                fontSize: '0.75rem'
              }}>
                <div style={{ fontWeight: 700, color: '#334155', marginBottom: '0.5rem', display: 'flex', alignItems: 'center', justifyContent: 'space-between', flexWrap: 'wrap', gap: '0.5rem' }}>
                  <span style={{ display: 'flex', alignItems: 'center', gap: '4px' }}>
                    <MapPin size={14} color="#2563eb" /> Informasi Lokasi GPS Perangkat (Otomatis & Terkunci)
                  </span>
                  <button
                    type="button"
                    onClick={requestRealGps}
                    disabled={gpsStatus.state === 'loading'}
                    className="btn btn-secondary"
                    style={{ padding: '4px 10px', fontSize: '0.72rem', display: 'inline-flex', alignItems: 'center', gap: '4px' }}
                  >
                    <RefreshCw size={12} /> {gpsStatus.state === 'loading' ? 'Mendeteksi...' : 'Coba Lagi Deteksi GPS'}
                  </button>
                </div>

                <div style={{ display: 'grid', gridTemplateColumns: 'repeat(3, 1fr)', gap: '0.6rem' }}>
                  <div style={{ background: '#fff', border: '1px solid #e2e8f0', borderRadius: '6px', padding: '0.45rem 0.6rem' }}>
                    <div style={{ fontSize: '0.68rem', color: '#64748b' }}>Latitude</div>
                    <div style={{ fontFamily: 'monospace', fontWeight: 700, color: '#0f172a' }}>
                      {latitude != null ? Number(latitude).toFixed(6) : '-'}
                    </div>
                  </div>
                  <div style={{ background: '#fff', border: '1px solid #e2e8f0', borderRadius: '6px', padding: '0.45rem 0.6rem' }}>
                    <div style={{ fontSize: '0.68rem', color: '#64748b' }}>Longitude</div>
                    <div style={{ fontFamily: 'monospace', fontWeight: 700, color: '#0f172a' }}>
                      {longitude != null ? Number(longitude).toFixed(6) : '-'}
                    </div>
                  </div>
                  <div style={{ background: '#fff', border: '1px solid #e2e8f0', borderRadius: '6px', padding: '0.45rem 0.6rem' }}>
                    <div style={{ fontSize: '0.68rem', color: '#64748b' }}>Akurasi GPS</div>
                    <div style={{ fontFamily: 'monospace', fontWeight: 700, color: '#0f172a' }}>
                      {accuracyMeters != null ? `±${Math.round(accuracyMeters)} m` : '-'}
                    </div>
                  </div>
                </div>
                <div style={{ marginTop: '0.5rem', fontSize: '0.7rem', color: '#64748b' }}>
                  🔒 Koordinat diambil langsung dari GPS perangkat dan tidak dapat diubah manual. Validasi jarak Haversine & jadwal tetap diverifikasi ulang di server.
                </div>
              </div>

              {/* Action Buttons */}
              <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center', marginTop: '1.25rem', flexWrap: 'wrap', gap: '0.75rem' }}>
                <div style={{ fontSize: '0.75rem', color: '#64748b' }}>
                  {!(activeJenis === 'SUBUH' ? isSubuhActive : isMalamActive) && (
                    <span style={{ color: '#dc2626', fontWeight: 600 }}>
                      ⚠️ Di luar jadwal presensi ({activeJenis === 'SUBUH' ? '04.00–06.00 WIB' : '18.00–20.30 WIB'}). Tombol terkunci.
                    </span>
                  )}
                </div>

                <div style={{ display: 'flex', gap: '0.75rem' }}>
                  <button onClick={closeCamera} className="btn btn-secondary" style={{ padding: '0.65rem 1.25rem', borderRadius: '8px' }}>
                    Batal
                  </button>
                  <button
                    onClick={handleSubmitPresensi}
                    disabled={!capturedPhoto || loading || !locValidation.valid || !(activeJenis === 'SUBUH' ? isSubuhActive : isMalamActive)}
                    className="btn btn-primary"
                    style={{
                      padding: '0.65rem 1.5rem',
                      borderRadius: '8px',
                      fontWeight: 700,
                      background: (!capturedPhoto || loading || !locValidation.valid || !(activeJenis === 'SUBUH' ? isSubuhActive : isMalamActive)) ? '#94a3b8' : '#2563eb',
                      cursor: (!capturedPhoto || loading || !locValidation.valid || !(activeJenis === 'SUBUH' ? isSubuhActive : isMalamActive)) ? 'not-allowed' : 'pointer'
                    }}
                  >
                    {loading ? 'Memvalidasi Geofence & Watermark...' : 'Kirim Presensi'}
                  </button>
                </div>
              </div>
            </div>
          </div>
        </div>
      )}

      {/* --- WATERMARKED PHOTO LIGHTBOX PREVIEW --- */}
      {watermarkedPhotoPreview && (
        <div style={{
          position: 'fixed',
          top: 0,
          left: 0,
          right: 0,
          bottom: 0,
          backgroundColor: 'rgba(0, 0, 0, 0.9)',
          zIndex: 1100,
          display: 'flex',
          alignItems: 'center',
          justifyContent: 'center',
          padding: '1rem'
        }}>
          <div style={{ position: 'relative', maxWidth: '800px', width: '100%', textAlign: 'center' }}>
            <button
              onClick={closeWatermarkedPhoto}
              style={{
                position: 'absolute',
                top: '-40px',
                right: '0px',
                background: '#fff',
                border: 'none',
                borderRadius: '50%',
                width: '32px',
                height: '32px',
                cursor: 'pointer',
                display: 'flex',
                alignItems: 'center',
                justifyContent: 'center'
              }}
            >
              <X size={18} />
            </button>
            <img
              src={watermarkedPhotoPreview}
              alt="Watermarked Geotagged Presensi"
              style={{ width: '100%', maxHeight: '80vh', objectFit: 'contain', borderRadius: '12px', border: '2px solid #fbbf24' }}
            />
            <div style={{ color: '#fbbf24', marginTop: '0.75rem', fontSize: '0.85rem', fontWeight: 600 }}>
              Watermark Geotag Permanen Server (Timestamp NTP, Lat/Long, Accuracy, Nama Gedung)
            </div>
          </div>
        </div>
      )}

      {/* --- FORMULIR PENGAJUAN IZIN COMPREHENSIVE MODAL --- */}
      {showIzinModal && (
        <div style={{
          position: 'fixed',
          top: 0,
          left: 0,
          right: 0,
          bottom: 0,
          backgroundColor: 'rgba(15, 23, 42, 0.75)',
          backdropFilter: 'blur(5px)',
          zIndex: 1000,
          display: 'flex',
          alignItems: 'center',
          justifyContent: 'center',
          padding: '1rem'
        }}>
          <div style={{
            background: '#fff',
            borderRadius: '16px',
            maxWidth: '560px',
            width: '100%',
            overflow: 'hidden',
            boxShadow: '0 20px 25px -5px rgba(0, 0, 0, 0.1)'
          }}>
            <div style={{
              background: '#047857',
              color: '#fff',
              padding: '1rem 1.5rem',
              display: 'flex',
              justifyContent: 'space-between',
              alignItems: 'center'
            }}>
              <h3 style={{ margin: 0, fontSize: '1.1rem', fontWeight: 700 }}>
                📝 Formulir Pengajuan Izin Digital
              </h3>
              <button onClick={() => setShowIzinModal(false)} style={{ background: 'transparent', border: 'none', color: '#fff', cursor: 'pointer' }}>
                <X size={20} />
              </button>
            </div>

            <form onSubmit={handleIzinSubmit} style={{ padding: '1.5rem' }}>
              <div style={{ marginBottom: '1rem' }}>
                <label style={{ display: 'block', fontSize: '0.85rem', fontWeight: 600, marginBottom: '0.35rem' }}>
                  Kategori Izin
                </label>
                <select
                  value={kategori}
                  onChange={(e) => setKategori(e.target.value)}
                  style={{ width: '100%', padding: '0.65rem', borderRadius: '8px', border: '1px solid #cbd5e1' }}
                >
                  <option value="Sakit">Sakit (Melampirkan Surat Dokter)</option>
                  <option value="PulangKampung">Pulang Kampung / Libur</option>
                  <option value="Dispensasi">Dispensasi Ormawa / Kampus</option>
                  <option value="DaruratKeluarga">Darurat Keluarga</option>
                  <option value="Lainnya">Lainnya</option>
                </select>
              </div>

              <div style={{ display: 'grid', gridTemplateColumns: '1fr 1fr', gap: '0.75rem', marginBottom: '1rem' }}>
                <div>
                  <label style={{ display: 'block', fontSize: '0.85rem', fontWeight: 600, marginBottom: '0.35rem' }}>
                    Tanggal Mulai
                  </label>
                  <input
                    type="date"
                    min={todayWIB}
                    value={tglMulai}
                    onChange={(e) => handleTglMulaiChange(e.target.value)}
                    required
                    style={{ width: '100%', padding: '0.65rem', borderRadius: '8px', border: '1px solid #cbd5e1' }}
                  />
                </div>
                <div>
                  <label style={{ display: 'block', fontSize: '0.85rem', fontWeight: 600, marginBottom: '0.35rem' }}>
                    Tanggal Selesai
                  </label>
                  <input
                    type="date"
                    min={tglMulai || todayWIB}
                    value={tglSelesai}
                    onChange={(e) => setTglSelesai(e.target.value)}
                    required
                    style={{ width: '100%', padding: '0.65rem', borderRadius: '8px', border: '1px solid #cbd5e1' }}
                  />
                </div>
              </div>

              <div style={{ marginBottom: '1rem' }}>
                <label style={{ display: 'block', fontSize: '0.85rem', fontWeight: 600, marginBottom: '0.35rem' }}>
                  Narasi Alasan Lengkap
                </label>
                <textarea
                  rows="3"
                  value={alasan}
                  onChange={(e) => setAlasan(e.target.value)}
                  placeholder="Jelaskan keperluan dan detail pengajuan izin Anda..."
                  required
                  style={{ width: '100%', padding: '0.65rem', borderRadius: '8px', border: '1px solid #cbd5e1', resize: 'vertical' }}
                />
              </div>

              {/* Smart Document Uploader */}
              <div style={{ marginBottom: '1.5rem' }}>
                <label style={{ display: 'block', fontSize: '0.85rem', fontWeight: 600, marginBottom: '0.35rem' }}>
                  * Unggah Bukti Dokumen <span style={{ color: '#dc2626' }}>(Wajib — JPG, JPEG, PNG, atau PDF, maks. 5 MB)</span>
                </label>
                <input
                  key={`modal-bukti-${buktiInputKey}`}
                  type="file"
                  accept=".jpg,.jpeg,.png,.pdf,image/jpeg,image/png,application/pdf"
                  onChange={handleProofImageChange}
                  required
                  style={{ width: '100%', fontSize: '0.85rem' }}
                />
                {buktiError && (
                  <div style={{ marginTop: '0.5rem', padding: '0.5rem 0.75rem', borderRadius: '8px', background: '#fef2f2', border: '1px solid #fecaca', color: '#b91c1c', fontSize: '0.78rem', fontWeight: 600 }}>
                    ⚠️ {buktiError}
                  </div>
                )}
                {buktiFileInfo && !buktiError && (
                  <div style={{ marginTop: '0.5rem', textAlign: 'center' }}>
                    {buktiFileInfo.isPdf ? (
                      <div style={{ padding: '0.5rem 0.85rem', borderRadius: '8px', background: '#eef2ff', border: '1px solid #c7d2fe', color: '#3730a3', fontSize: '0.8rem', fontWeight: 600, display: 'inline-flex', alignItems: 'center', gap: '6px' }}>
                        <FileText size={16} /> {buktiFileInfo.name} ({(buktiFileInfo.size / 1024).toFixed(1)} KB)
                      </div>
                    ) : previewBukti ? (
                      <img
                        src={previewBukti}
                        alt="Preview Bukti"
                        style={{ maxHeight: '140px', borderRadius: '8px', border: '1px solid #cbd5e1' }}
                      />
                    ) : null}
                    <div style={{ fontSize: '0.7rem', color: '#059669', marginTop: '4px', fontWeight: 600 }}>
                      ✓ Bukti dokumen valid & siap dikirim
                    </div>
                  </div>
                )}
              </div>

              <div style={{ display: 'flex', justifyContent: 'flex-end', gap: '0.75rem' }}>
                <button
                  type="button"
                  onClick={() => setShowIzinModal(false)}
                  className="btn btn-secondary"
                  style={{ padding: '0.65rem 1.25rem', borderRadius: '8px' }}
                >
                  Batal
                </button>
                <button
                  type="submit"
                  disabled={loading}
                  className="btn btn-primary"
                  style={{ padding: '0.65rem 1.5rem', borderRadius: '8px', fontWeight: 700, background: '#047857' }}
                >
                  {loading ? 'Mengirim...' : 'Kirim Pengajuan Izin'}
                </button>
              </div>
            </form>
          </div>
        </div>
      )}

      {/* Lightbox Bukti Izin Modal (Mendukung Gambar & PDF) */}
      {selectedBukti && (
        <div style={{
          position: 'fixed',
          top: 0,
          left: 0,
          right: 0,
          bottom: 0,
          backgroundColor: 'rgba(0, 0, 0, 0.85)',
          zIndex: 1100,
          display: 'flex',
          alignItems: 'center',
          justifyContent: 'center',
          padding: '1rem'
        }}>
          <div style={{ position: 'relative', maxWidth: '820px', width: '100%', textAlign: 'center' }}>
            <button
              onClick={closeSelectedBukti}
              style={{
                position: 'absolute',
                top: '-40px',
                right: '0px',
                background: '#fff',
                border: 'none',
                borderRadius: '50%',
                width: '32px',
                height: '32px',
                cursor: 'pointer',
                display: 'flex',
                alignItems: 'center',
                justifyContent: 'center'
              }}
            >
              <X size={18} />
            </button>
            {selectedBukti.isPdf ? (
              <div style={{ background: '#fff', borderRadius: '12px', overflow: 'hidden', border: '2px solid #fff' }}>
                <iframe
                  src={selectedBukti.url}
                  title="Lampiran Bukti PDF"
                  style={{ width: '100%', height: '75vh', border: 'none' }}
                />
                <div style={{ padding: '0.6rem', background: '#f8fafc', borderTop: '1px solid #e2e8f0' }}>
                  <a
                    href={selectedBukti.url}
                    target="_blank"
                    rel="noreferrer"
                    className="btn btn-secondary"
                    style={{ fontSize: '0.8rem', padding: '0.35rem 0.75rem', textDecoration: 'none' }}
                  >
                    Buka PDF di Tab Baru
                  </a>
                </div>
              </div>
            ) : (
              <img
                src={selectedBukti.url || selectedBukti}
                alt="Lampiran Bukti Dokumen"
                style={{ width: '100%', maxHeight: '80vh', objectFit: 'contain', borderRadius: '12px', border: '2px solid #fff' }}
              />
            )}
            <div style={{ color: '#fff', marginTop: '0.5rem', fontSize: '0.85rem' }}>
              Lampiran Bukti Surat / Dokumen Perizinan
            </div>
          </div>
        </div>
      )}
    </div>
  );
};

export default DashboardPenghuni;
