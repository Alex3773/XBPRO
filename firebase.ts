import { getApp, getApps, initializeApp, type FirebaseApp } from 'firebase/app';
import { getAuth, GoogleAuthProvider, type Auth } from 'firebase/auth';
import { getFirestore, type Firestore } from 'firebase/firestore';
import { getStorage, type FirebaseStorage } from 'firebase/storage';

export const FIREBASE_CONFIG = {
  apiKey: import.meta.env.VITE_FIREBASE_API_KEY || 'AIzaSyAoFuiFzkpTM2EnsgWS_9AIRGfUuTb5HVw',
  authDomain:
    import.meta.env.VITE_FIREBASE_AUTH_DOMAIN ||
    'gen-lang-client-0177720116.firebaseapp.com',
  projectId: import.meta.env.VITE_FIREBASE_PROJECT_ID || 'gen-lang-client-0177720116',
  storageBucket:
    import.meta.env.VITE_FIREBASE_STORAGE_BUCKET ||
    'gen-lang-client-0177720116.firebasestorage.app',
  messagingSenderId:
    import.meta.env.VITE_FIREBASE_MESSAGING_SENDER_ID || '505718688150',
  appId:
    import.meta.env.VITE_FIREBASE_APP_ID ||
    '1:505718688150:web:hbkalinkovichi2512',
};

export const FIRESTORE_DATABASE_ID =
  import.meta.env.VITE_FIREBASE_DATABASE_ID ||
  'ai-studio-android-e056a38d-fa3e-432c-af12-8bf2e80a42d9';

export const WEB_OAUTH_CLIENT_ID =
  '505718688150-tf5i0cs7hml0rmg0jmd8en2386qgh8jn.apps.googleusercontent.com';

export const firebaseApp: FirebaseApp =
  getApps().length > 0 ? getApp() : initializeApp(FIREBASE_CONFIG);

export const auth: Auth = getAuth(firebaseApp);
export const db: Firestore = getFirestore(firebaseApp, FIRESTORE_DATABASE_ID);
export const storage: FirebaseStorage = getStorage(firebaseApp);

export const googleProvider = new GoogleAuthProvider();
googleProvider.setCustomParameters({
  prompt: 'select_account',
});
