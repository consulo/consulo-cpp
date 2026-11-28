#define UE_JOIN(A, B) A##B
#define TEXT(x) L##x
#define AUTORTFM_DISABLE
#define UE_STATIC_ASSERT_WARN(bExpression, Message) \
	struct UE_JOIN(FStaticWarningMsg_, __LINE__) { \
		[[deprecated(Message)]] \
		static constexpr int condition(TStaticDeprecateExpression<true>) { return 1; } \
		static constexpr int condition(TStaticDeprecateExpression<false>) { return 1; } \
	}; \
	enum class UE_JOIN(EStaticWarningMsg_, __LINE__) { Value = UE_JOIN(FStaticWarningMsg_, __LINE__)::condition(TStaticDeprecateExpression<!(bExpression)>()) }
#define PER_MODULE_BOILERPLATE_ANYLINK(ModuleImplClass, ModuleName)
#define IMPLEMENT_MODULE( ModuleImplClass, ModuleName ) \
	AUTORTFM_DISABLE static IModuleInterface* Initialize##ModuleName##Module() \
	{ \
		return new ModuleImplClass(); \
	} \
	static FModuleInitializerEntry ModuleName##InitializerEntry(TEXT(#ModuleName), Initialize##ModuleName##Module, TEXT(UE_MODULE_NAME)); \
	extern "C" AUTORTFM_DISABLE void IMPLEMENT_MODULE_##ModuleName() { UE_STATIC_ASSERT_WARN(UE::Core::Private::ModuleNameEquals(#ModuleName, UE_MODULE_NAME ), "Module name mismatch (" #ModuleName " != " UE_MODULE_NAME ")."); } \
	PER_MODULE_BOILERPLATE_ANYLINK(ModuleImplClass, ModuleName)
#define IMPLEMENT_GAME_MODULE( ModuleImplClass, ModuleName ) \
	IMPLEMENT_MODULE( ModuleImplClass, ModuleName )
#define IMPLEMENT_TARGET_NAME_REGISTRATION() \
	struct FTargetNameRegistration \
	{ \
		FTargetNameRegistration() \
		{ \
			FPlatformMisc::SetUBTTargetName(TEXT(UE_STRINGIZE(UE_TARGET_NAME))); \
		} \
	} GTargetNameRegistration;
#define IMPLEMENT_PRIMARY_GAME_MODULE( ModuleImplClass, ModuleName, GameName ) \
	IMPLEMENT_SIGNING_KEY_REGISTRATION() \
	IMPLEMENT_ENCRYPTION_KEY_REGISTRATION() \
	IMPLEMENT_TARGET_NAME_REGISTRATION() \
	IMPLEMENT_GAME_MODULE( ModuleImplClass, ModuleName )

IMPLEMENT_PRIMARY_GAME_MODULE(FDefaultGameModuleImpl, MmoClient, "MmoClient");
