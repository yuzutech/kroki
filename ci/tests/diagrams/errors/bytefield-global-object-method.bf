(let [global ((aget (list 1 2) "U"))]
  (draw-box (str (aget global "process")) {:span 4}))
