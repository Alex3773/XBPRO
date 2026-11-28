import React, { useState } from 'react';
import {
  AuthGateScreen,
  EndOfLessonsModal,
  NewYearAtmosphere,
  PrivacyConsentOverlay,
  SplashScreen,
  StateOverlays,
  StudentRegistrationModal,
  ToastStack,
} from './components/StateOverlays';
import { NavigationShell, type MainTabId } from './components/NavigationShell';
import { HbkProvider, useHbk } from './services/hbkStore';
import { AdminPanelScreen } from './screens/AdminPanelScreen';
import { FriendsScreen } from './screens/FriendsScreen';
import { GroupsScreen } from './screens/GroupsScreen';
import { NewsScreen } from './screens/NewsScreen';
import { NotificationsScreen } from './screens/NotificationsScreen';
import { ProfileCustomizationScreen } from './screens/ProfileCustomizationScreen';
import { ProfileScreen, type ProfileSubScreen } from './screens/ProfileScreen';
import { PublicProfileScreen } from './screens/PublicProfileScreen';
import { ScheduleScreen } from './screens/ScheduleScreen';
import { SettingsModal } from './screens/SettingsModal';
import { StudentPassScreen } from './screens/StudentPassScreen';
import { SubstitutionsScreen } from './screens/SubstitutionsScreen';
import { SupportModal } from './screens/SupportModal';
import { TeachersScreen } from './screens/TeachersScreen';
import { UsersScreen } from './screens/UsersScreen';
import './styles/app.css';

const AppContent: React.FC = () => {
  const {
    authReady,
    firebaseUser,
    userProfile,
    isPrivacyAccepted,
    maintenance,
    serverHealth,
  } = useHbk();

  const [activeTab, setActiveTab] = useState<MainTabId>('schedule');
  const [profileSubScreen, setProfileSubScreen] = useState<ProfileSubScreen | null>(null);
  const [publicProfileUid, setPublicProfileUid] = useState<string | null>(null);
  const [teacherDetailId, setTeacherDetailId] = useState<string | null>(null);

  if (!authReady) {
    return <SplashScreen />;
  }

  if (maintenance.enabled) {
    return <StateOverlays.MaintenanceOverlay message={maintenance.message} />;
  }

  if (!isPrivacyAccepted) {
    return (
      <>
        <SplashScreen />
        <PrivacyConsentOverlay />
      </>
    );
  }

  if (!firebaseUser) {
    return <AuthGateScreen />;
  }

  if (userProfile?.isBlocked) {
    return <StateOverlays.BlockedAccountOverlay reason={userProfile.blockReason} />;
  }

  if (userProfile?.isDeleted) {
    return <StateOverlays.DeletedAccountOverlay />;
  }

  if (!userProfile?.isProfileCompleted) {
    return <StudentRegistrationModal />;
  }

  const navigateToProfileSub = (sub: ProfileSubScreen) => {
    setPublicProfileUid(null);
    setTeacherDetailId(null);
    setProfileSubScreen(sub);
  };

  const openPublicProfile = (uid: string) => {
    setTeacherDetailId(null);
    setProfileSubScreen(null);
    setPublicProfileUid(uid);
  };

  const openTeacherDetail = (teacherId: string) => {
    setPublicProfileUid(null);
    setProfileSubScreen('teachers');
    setTeacherDetailId(teacherId);
  };

  const renderActiveScreen = () => {
    // If viewing a public profile from anywhere
    if (publicProfileUid) {
      return (
        <PublicProfileScreen
          targetUid={publicProfileUid}
          onBack={() => setPublicProfileUid(null)}
        />
      );
    }

    // If inside Profile sub-screens
    if (activeTab === 'profile' && profileSubScreen) {
      switch (profileSubScreen) {
        case 'customization':
          return <ProfileCustomizationScreen onBack={() => setProfileSubScreen(null)} />;
        case 'student_pass':
          return <StudentPassScreen onBack={() => setProfileSubScreen(null)} />;
        case 'teachers':
          return (
            <TeachersScreen
              initialTeacherId={teacherDetailId}
              onBack={() => {
                setTeacherDetailId(null);
                setProfileSubScreen(null);
              }}
              onOpenPublicProfile={openPublicProfile}
            />
          );
        case 'substitutions':
          return <SubstitutionsScreen onBack={() => setProfileSubScreen(null)} />;
        case 'users':
          return (
            <UsersScreen
              onBack={() => setProfileSubScreen(null)}
              onOpenPublicProfile={openPublicProfile}
            />
          );
        case 'friends':
          return (
            <FriendsScreen
              onBack={() => setProfileSubScreen(null)}
              onOpenPublicProfile={openPublicProfile}
            />
          );
        case 'notifications':
          return <NotificationsScreen onBack={() => setProfileSubScreen(null)} />;
        case 'support':
          return <SupportModal onBack={() => setProfileSubScreen(null)} />;
        case 'settings':
          return <SettingsModal onBack={() => setProfileSubScreen(null)} />;
        case 'admin':
          return <AdminPanelScreen onBack={() => setProfileSubScreen(null)} />;
      }
    }

    // Main 4 Tabs
    switch (activeTab) {
      case 'schedule':
        return (
          <ScheduleScreen
            onOpenGroups={() => setActiveTab('groups')}
            onOpenSubstitutions={() => {
              setActiveTab('profile');
              setProfileSubScreen('substitutions');
            }}
            onOpenNotifications={() => {
              setActiveTab('profile');
              setProfileSubScreen('notifications');
            }}
            onOpenSettings={() => {
              setActiveTab('profile');
              setProfileSubScreen('settings');
            }}
            onOpenTeacher={openTeacherDetail}
          />
        );
      case 'groups':
        return <GroupsScreen onGroupSelected={() => setActiveTab('schedule')} />;
      case 'news':
        return <NewsScreen onOpenPublicProfile={openPublicProfile} />;
      case 'profile':
        return <ProfileScreen onNavigateSubScreen={navigateToProfileSub} />;
    }
  };

  return (
    <NavigationShell
      activeTab={activeTab}
      onSelectTab={(tab) => {
        setProfileSubScreen(null);
        setPublicProfileUid(null);
        setTeacherDetailId(null);
        setActiveTab(tab);
      }}
    >
      <NewYearAtmosphere />
      <StateOverlays.RoleGrantedOverlay />
      <ToastStack />
      {renderActiveScreen()}
    </NavigationShell>
  );
};

export function App() {
  return (
    <HbkProvider>
      <AppContent />
    </HbkProvider>
  );
}

export default App;
