(let [global ((fn [] (this-as self self)))]
  (draw-box (str (aget global "process")) {:span 4}))
