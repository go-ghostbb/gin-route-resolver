package syscall

var env []string

func Getenv(key string) (value string, found bool) {
	for _, s := range env {
		for i := 0; i < len(s); i++ {
			if s[i] == '=' {
				return s[i+1:], true
			}
		}
	}
	return "", false
}
