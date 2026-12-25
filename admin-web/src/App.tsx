import React from 'react';
import { BrowserRouter, Routes, Route, Navigate } from 'react-router-dom';
import Login from './pages/Login';
import AdminLayout from './layouts/AdminLayout';
import Dashboard from './pages/Dashboard';
import PaymentVerification from './pages/PaymentVerification';
import ContentAudit from './pages/ContentAudit';
import PublishedGoodsManage from './pages/PublishedGoodsManage';
import KycAudit from './pages/KycAudit';
import UserManagement from './pages/UserManagement';
import { MerchantManagement } from './pages/MerchantManagement';
import CategoryManagement from './pages/CategoryManagement';
import GovernanceCenter from './pages/GovernanceCenter';
import { SystemSecurity } from './pages/SystemSecurity';
import AppVersionManagement from './pages/AppVersionManagement';
import ServerSecurityMonitor from './pages/ServerSecurityMonitor';
import ServiceStatusMonitor from './pages/ServiceStatusMonitor';
import { ADMIN_TOKEN_KEY } from './utils/axios';

class ErrorBoundary extends React.Component<
  { children: React.ReactNode },
  { hasError: boolean; message: string }
> {
  constructor(props: { children: React.ReactNode }) {
    super(props);
    this.state = { hasError: false, message: '' };
  }

  static getDerivedStateFromError(error: Error) {
    return { hasError: true, message: error.message || '页面渲染异常' };
  }

  render() {
    if (this.state.hasError) {
      return (
        <div className="flex items-center justify-center min-h-screen" style={{ padding: 24 }}>
          <div className="md-card" style={{ maxWidth: 460 }}>
            <h2 style={{ color: 'var(--g-red)', marginBottom: 8 }}>控制台页面发生异常</h2>
            <p className="text-muted mb-4">{this.state.message}</p>
            <button className="md-btn md-btn-primary" onClick={() => window.location.reload()}>
              重新加载页面
            </button>
          </div>
        </div>
      );
    }
    return this.props.children;
  }
}

const ProtectedRoute = ({ children }: { children: React.ReactNode }) => {
  const token = localStorage.getItem(ADMIN_TOKEN_KEY);
  if (!token) {
    return <Navigate to="/login" replace />;
  }
  return <>{children}</>;
};

export default function App() {
  return (
    <ErrorBoundary>
      <BrowserRouter basename="/admin-web">
        <Routes>
          <Route path="/login" element={<Login />} />

          <Route
            path="/"
            element={
              <ProtectedRoute>
                <AdminLayout />
              </ProtectedRoute>
            }
          >
            <Route index element={<Navigate to="/dashboard" replace />} />
            <Route path="dashboard" element={<Dashboard />} />
            <Route path="payments" element={<PaymentVerification />} />
            <Route path="users" element={<UserManagement />} />
            <Route path="content" element={<ContentAudit />} />
            <Route path="published-posts" element={<PublishedGoodsManage />} />
            <Route path="kyc" element={<KycAudit />} />
            <Route path="categories" element={<CategoryManagement />} />
            <Route path="merchants" element={<MerchantManagement />} />
            <Route path="governance" element={<GovernanceCenter />} />
            <Route path="server-security" element={<ServerSecurityMonitor />} />
            <Route path="service-status" element={<ServiceStatusMonitor />} />
            <Route path="settings" element={<SystemSecurity />} />
            <Route path="app-version" element={<AppVersionManagement />} />
          </Route>

          <Route path="*" element={<Navigate to="/login" replace />} />
        </Routes>
      </BrowserRouter>
    </ErrorBoundary>
  );
}
