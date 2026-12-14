package model

// Base 會被內嵌到其他 struct，欄位攤平到外層。
type Base struct {
	ID int64 `json:"id" example:"7"`
}

type Role string

// CreateUser 是建立使用者的 request body。
type CreateUser struct {
	Base
	Name    string   `json:"name" example:"Alice"`
	Email   string   `json:"email" example:"alice@example.com"`
	Role    Role     `json:"role" example:"admin"`
	Tags    []string `json:"tags,omitempty"`
	Profile *Profile `json:"profile"`
	Secret  string   `json:"-"` // 不會出現在 JSON 範例裡
}

type Profile struct {
	Age     int       `json:"age" example:"30"`
	Address []Address `json:"address"`
}

type Address struct {
	City string `json:"city" example:"Taipei"`
}
