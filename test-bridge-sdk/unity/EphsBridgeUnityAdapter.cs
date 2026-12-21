using System;
using UnityEngine;

namespace Ephs.TestBridge
{
    /// <summary>
    /// Drop-in Unity adapter for authorized offline/test builds.
    /// Bridges EphsTestBridgeService (Android Messenger IPC) to Unity Time.timeScale
    /// and exposes IsOneHitDamageEnabled for offline enemy damage logic.
    /// </summary>
    public sealed class EphsBridgeUnityAdapter : MonoBehaviour
    {
        [Header("Authorized Offline/Test Build Settings")]
        [SerializeField] private string buildTag = "oopsie-croco-offline-test";
        [Tooltip("Highest speed multiplier actually verified stable on target hardware.")]
        [SerializeField] private float verifiedMaxStableSpeed = 4.0f;

        public static bool IsOneHitDamageEnabled { get; private set; }
        public static float CurrentSpeedMultiplier { get; private set; } = 1.0f;

        private float _baseFixedDeltaTime;
#if UNITY_ANDROID && !UNITY_EDITOR
        private AndroidJavaProxy _hooksProxy;
#endif

        private void Awake()
        {
            _baseFixedDeltaTime = Time.fixedDeltaTime;
            DontDestroyOnLoad(gameObject);
            RegisterAndroidHooks();
        }

        private void OnDisable()
        {
            RestoreDefaults();
        }

        private void OnApplicationQuit()
        {
            RestoreDefaults();
            UnregisterAndroidHooks();
        }

        public void ApplyOneHitDamage(bool enabled)
        {
            IsOneHitDamageEnabled = enabled;
        }

        public float ApplyGameSpeed(float requestedMultiplier)
        {
            float maxCap = Mathf.Max(1.0f, verifiedMaxStableSpeed);
            float clamped = Mathf.Clamp(requestedMultiplier, 1.0f, maxCap);
            Time.timeScale = clamped;
            Time.fixedDeltaTime = _baseFixedDeltaTime / clamped;
            CurrentSpeedMultiplier = clamped;
            return clamped;
        }

        public float RestoreNormalSpeed()
        {
            Time.timeScale = 1.0f;
            Time.fixedDeltaTime = _baseFixedDeltaTime;
            CurrentSpeedMultiplier = 1.0f;
            return 1.0f;
        }

        private void RestoreDefaults()
        {
            IsOneHitDamageEnabled = false;
            RestoreNormalSpeed();
        }

        private void RegisterAndroidHooks()
        {
#if UNITY_ANDROID && !UNITY_EDITOR
            try
            {
                _hooksProxy = new HooksProxy(this, buildTag, verifiedMaxStableSpeed);
                using var registry = new AndroidJavaClass("com.oopsie.croco.ephsbridge.EphsGameHooksRegistry");
                registry.CallStatic("register", _hooksProxy);
            }
            catch (Exception ex)
            {
                Debug.LogWarning($"[EPHS] Failed to register Android test bridge hooks: {ex.Message}");
            }
#endif
        }

        private void UnregisterAndroidHooks()
        {
#if UNITY_ANDROID && !UNITY_EDITOR
            if (_hooksProxy == null) return;
            try
            {
                using var registry = new AndroidJavaClass("com.oopsie.croco.ephsbridge.EphsGameHooksRegistry");
                registry.CallStatic("unregister", _hooksProxy);
            }
            catch (Exception ex)
            {
                Debug.LogWarning($"[EPHS] Failed to unregister Android test bridge hooks: {ex.Message}");
            }
            finally
            {
                _hooksProxy = null;
            }
#endif
        }

#if UNITY_ANDROID && !UNITY_EDITOR
        private sealed class HooksProxy : AndroidJavaProxy
        {
            private readonly EphsBridgeUnityAdapter _owner;
            private readonly string _buildTag;
            private readonly float _maxSpeed;

            public HooksProxy(EphsBridgeUnityAdapter owner, string buildTag, float maxSpeed)
                : base("com.oopsie.croco.ephsbridge.EphsGameHooks")
            {
                _owner = owner;
                _buildTag = buildTag;
                _maxSpeed = maxSpeed;
            }

            public string getBuildTag() => _buildTag;
            public bool getSupportsOneHitDamage() => true;
            public bool getSupportsGameSpeed() => true;
            public JavaFloat getVerifiedMaxStableSpeed() => new JavaFloat(_maxSpeed);
            public bool isOneHitDamageEnabled() => IsOneHitDamageEnabled;
            public float getCurrentGameSpeed() => CurrentSpeedMultiplier;
            public bool setOneHitDamage(bool enabled) { _owner.ApplyOneHitDamage(enabled); return IsOneHitDamageEnabled; }
            public float setGameSpeed(float multiplier) => _owner.ApplyGameSpeed(multiplier);
            public float resetGameSpeed() => _owner.RestoreNormalSpeed();
        }

        private sealed class JavaFloat : AndroidJavaObject
        {
            public JavaFloat(float value) : base("java.lang.Float", value) { }
        }
#endif
    }
}
