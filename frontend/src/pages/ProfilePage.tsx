import { useState, type FormEvent } from 'react'
import { useNavigate } from 'react-router-dom'
import { KeyRound, LogOut, Save } from 'lucide-react'
import { extractApiError } from '../api/client'
import { userApi } from '../api/userApi'
import { StatusBadge } from '../components/StatusBadge'
import { useAuth } from '../context/AuthContext'
import { useToast } from '../context/ToastContext'
import { formatDate } from '../utils/format'

const PASSWORD_REGEX = /^(?=.*[a-z])(?=.*[A-Z])(?=.*\d).{8,128}$/

export function ProfilePage() {
  const { user, setUser, logout } = useAuth()
  const { notifySuccess, notifyError, notifyInfo } = useToast()
  const navigate = useNavigate()

  const [firstName, setFirstName] = useState(user?.firstName ?? '')
  const [lastName, setLastName] = useState(user?.lastName ?? '')
  const [phoneNumber, setPhoneNumber] = useState(user?.phoneNumber ?? '')
  const [savingProfile, setSavingProfile] = useState(false)

  const [currentPassword, setCurrentPassword] = useState('')
  const [newPassword, setNewPassword] = useState('')
  const [confirmPassword, setConfirmPassword] = useState('')
  const [savingPassword, setSavingPassword] = useState(false)
  const [passwordError, setPasswordError] = useState<string | null>(null)

  if (!user) return null

  async function handleSaveProfile(e: FormEvent) {
    e.preventDefault()
    if (!firstName.trim() || !lastName.trim()) {
      notifyError('First name and last name are required.')
      return
    }
    setSavingProfile(true)
    try {
      const updated = await userApi.updateMe({
        firstName: firstName.trim(),
        lastName: lastName.trim(),
        phoneNumber: phoneNumber.trim() || undefined,
      })
      setUser(updated)
      notifySuccess('Profile updated successfully.')
    } catch (err) {
      notifyError(extractApiError(err, 'Failed to update profile.'))
    } finally {
      setSavingProfile(false)
    }
  }

  async function handleChangePassword(e: FormEvent) {
    e.preventDefault()
    setPasswordError(null)
    if (!currentPassword || !newPassword) {
      setPasswordError('Please fill in your current and new password.')
      return
    }
    if (!PASSWORD_REGEX.test(newPassword)) {
      setPasswordError(
        'New password must be at least 8 characters and include uppercase, lowercase, and a number.',
      )
      return
    }
    if (newPassword !== confirmPassword) {
      setPasswordError('New passwords do not match.')
      return
    }

    setSavingPassword(true)
    try {
      await userApi.changePassword({ currentPassword, newPassword })
      setCurrentPassword('')
      setNewPassword('')
      setConfirmPassword('')
      notifySuccess('Password changed successfully.')
    } catch (err) {
      setPasswordError(extractApiError(err, 'Unable to change password.'))
    } finally {
      setSavingPassword(false)
    }
  }

  async function handleLogout() {
    await logout()
    notifyInfo('You have been signed out.')
    navigate('/login')
  }

  return (
    <div>
      <div className="page-header">
        <div>
          <h1 className="page-title">My Profile</h1>
          <p className="page-subtitle">Manage your account details and password.</p>
        </div>
        <button type="button" className="btn btn-secondary" onClick={handleLogout}>
          <LogOut size={16} />
          Sign Out
        </button>
      </div>

      <div className="card">
        <h2 className="card-title">Account Summary</h2>
        <div className="meta-grid">
          <div className="meta-item">
            <div className="meta-item-label">Full Name</div>
            <div className="meta-item-value">
              {user.firstName} {user.lastName}
            </div>
          </div>
          <div className="meta-item">
            <div className="meta-item-label">Email</div>
            <div className="meta-item-value" style={{ fontSize: '0.94rem', wordBreak: 'break-word' }}>
              {user.email}
            </div>
          </div>
          <div className="meta-item">
            <div className="meta-item-label">Roles</div>
            <div className="meta-item-value" style={{ display: 'flex', gap: '0.35rem', flexWrap: 'wrap' }}>
              {user.roles.map((role) => (
                <StatusBadge key={role} status={role} />
              ))}
            </div>
          </div>
          <div className="meta-item">
            <div className="meta-item-label">Member Since</div>
            <div className="meta-item-value">{formatDate(user.createdAt)}</div>
          </div>
        </div>
      </div>

      <div className="card">
        <h2 className="card-title">Edit Profile Information</h2>
        <form className="form-grid" onSubmit={handleSaveProfile}>
          <div className="form-row-2">
            <div className="form-field">
              <label htmlFor="prof-first-name" className="form-label">
                First Name
              </label>
              <input
                id="prof-first-name"
                type="text"
                className="input"
                value={firstName}
                onChange={(e) => setFirstName(e.target.value)}
                required
              />
            </div>

            <div className="form-field">
              <label htmlFor="prof-last-name" className="form-label">
                Last Name
              </label>
              <input
                id="prof-last-name"
                type="text"
                className="input"
                value={lastName}
                onChange={(e) => setLastName(e.target.value)}
                required
              />
            </div>
          </div>

          <div className="form-field" style={{ maxWidth: '380px' }}>
            <label htmlFor="prof-phone" className="form-label">
              Phone Number
            </label>
            <input
              id="prof-phone"
              type="tel"
              className="input"
              value={phoneNumber}
              onChange={(e) => setPhoneNumber(e.target.value)}
              placeholder="+1 555 010 2030"
            />
          </div>

          <div>
            <button type="submit" className="btn btn-primary" disabled={savingProfile}>
              <Save size={16} />
              {savingProfile ? 'Saving...' : 'Save Changes'}
            </button>
          </div>
        </form>
      </div>

      <div className="card">
        <h2 className="card-title">Change Password</h2>
        {passwordError && (
          <div className="alert alert-error" role="alert">
            {passwordError}
          </div>
        )}
        <form className="form-grid" style={{ maxWidth: '460px' }} onSubmit={handleChangePassword}>
          <div className="form-field">
            <label htmlFor="cur-pwd" className="form-label">
              Current Password
            </label>
            <input
              id="cur-pwd"
              type="password"
              className="input"
              value={currentPassword}
              onChange={(e) => setCurrentPassword(e.target.value)}
              autoComplete="current-password"
              required
            />
          </div>
          <div className="form-field">
            <label htmlFor="new-pwd" className="form-label">
              New Password
            </label>
            <input
              id="new-pwd"
              type="password"
              className="input"
              value={newPassword}
              onChange={(e) => setNewPassword(e.target.value)}
              autoComplete="new-password"
              required
            />
          </div>
          <div className="form-field">
            <label htmlFor="confirm-pwd" className="form-label">
              Confirm New Password
            </label>
            <input
              id="confirm-pwd"
              type="password"
              className="input"
              value={confirmPassword}
              onChange={(e) => setConfirmPassword(e.target.value)}
              autoComplete="new-password"
              required
            />
          </div>
          <div>
            <button type="submit" className="btn btn-primary" disabled={savingPassword}>
              <KeyRound size={16} />
              {savingPassword ? 'Updating...' : 'Update Password'}
            </button>
          </div>
        </form>
      </div>
    </div>
  )
}
