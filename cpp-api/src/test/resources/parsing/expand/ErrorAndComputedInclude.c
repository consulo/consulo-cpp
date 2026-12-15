#define NAME Linux
#define JOIN(A, B) A##B
#define STRINGIZE2(X) #X
#define STRINGIZE(X) STRINGIZE2(X)
#define PLATFORM_HEADER(Suffix) STRINGIZE(JOIN(NAME/NAME, Suffix))
#include PLATFORM_HEADER(Platform.h)
#ifndef PLATFORM_DESKTOP
	#error "PLATFORM_DESKTOP must be defined"
#endif
#ifndef PLATFORM_COMPILER_SUPPORTS_BUILTIN_BITCAST
	#error PLATFORM_COMPILER_SUPPORTS_BUILTIN_BITCAST should have been defined by now
#endif
#warning not everything is set up
#line 20 "Platform.h"
int after;
